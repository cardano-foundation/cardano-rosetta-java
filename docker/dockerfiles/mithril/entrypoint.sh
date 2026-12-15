#!/bin/bash

download_mithril_snapshot() {
    echo "Downloading Mithril Snapshot..."
    export CARDANO_NETWORK=$NETWORK
    case $NETWORK in
    mainnet)
      AGGREGATOR_ENDPOINT=${AGGREGATOR_ENDPOINT:-https://aggregator.release-mainnet.api.mithril.network/aggregator}
      GENESIS_VERIFICATION_KEY=${GENESIS_VERIFICATION_KEY:-$(wget -q -O - https://raw.githubusercontent.com/input-output-hk/mithril/main/mithril-infra/configuration/release-mainnet/genesis.vkey)}
      ANCILLARY_VERIFICATION_KEY=${ANCILLARY_VERIFICATION_KEY:-$(wget -q -O - https://raw.githubusercontent.com/input-output-hk/mithril/main/mithril-infra/configuration/release-mainnet/ancillary.vkey)}
      ;;
    preprod)
      AGGREGATOR_ENDPOINT=${AGGREGATOR_ENDPOINT:-https://aggregator.release-preprod.api.mithril.network/aggregator}
      GENESIS_VERIFICATION_KEY=${GENESIS_VERIFICATION_KEY:-$(wget -q -O - https://raw.githubusercontent.com/input-output-hk/mithril/main/mithril-infra/configuration/release-preprod/genesis.vkey)}
      ANCILLARY_VERIFICATION_KEY=${ANCILLARY_VERIFICATION_KEY:-$(wget -q -O - https://raw.githubusercontent.com/input-output-hk/mithril/main/mithril-infra/configuration/release-preprod/ancillary.vkey)}
      ;;
    preview)
      AGGREGATOR_ENDPOINT=${AGGREGATOR_ENDPOINT:-https://aggregator.pre-release-preview.api.mithril.network/aggregator}
      GENESIS_VERIFICATION_KEY=${GENESIS_VERIFICATION_KEY:-$(wget -q -O - https://raw.githubusercontent.com/input-output-hk/mithril/main/mithril-infra/configuration/pre-release-preview/genesis.vkey)}
      ANCILLARY_VERIFICATION_KEY=${ANCILLARY_VERIFICATION_KEY:-$(wget -q -O - https://raw.githubusercontent.com/input-output-hk/mithril/main/mithril-infra/configuration/pre-release-preview/ancillary.vkey)}
      ;;
    esac
    echo "Listing content of /node dir:"
    ls -la /node

    # One-time --allow-override gate. Mithril 2617.0 dropped the v1 backend; the
    # v2 backend refuses to download into a non-empty dir unless --allow-override
    # is set. We want that override exactly ONCE -- to migrate a legacy
    # (v1 / pre-v2-aware) /node -- then never again, otherwise every restart
    # would clobber an already-synced (and possibly ahead) node DB. The marker
    # is written by THIS script after a successful download, so its presence
    # means "this v2-aware entrypoint already restored here". It is a provenance
    # flag, not a snapshot-format probe. /node is a bind mount
    # (${CARDANO_NODE_DIR}:/node in docker-compose-node.yaml) so the marker
    # persists across restarts.
    MITHRIL_V2_MARKER="/node/.mithril-v2.done"
    OVERRIDE=""
    if [ -n "$(ls -A /node 2>/dev/null)" ] && [ ! -f "$MITHRIL_V2_MARKER" ]; then
        echo "Pre-existing /node data without v2 marker -> one-time --allow-override (v1->v2 migration)"
        OVERRIDE="--allow-override"
    fi

    mithril-client cardano-db download latest --include-ancillary --ancillary-verification-key $ANCILLARY_VERIFICATION_KEY --download-dir /node $OVERRIDE &
    MITHRIL_PID=$!
    wait $MITHRIL_PID
    MITHRIL_RC=$?

    # Write the marker only on a genuinely successful download. In steady state
    # (marker present, dir non-empty, no override) mithril-client exits non-zero
    # BY DESIGN -- that is expected, not a failure: we keep the existing DB. The
    # script still exits 0 (bare `exit` below) so downstream services gated on
    # service_completed_successfully are never blocked on restart.
    if [ "$MITHRIL_RC" -eq 0 ]; then
        touch "$MITHRIL_V2_MARKER"
        # A restored snapshot (with --include-ancillary) holds the ledger state in the InMemory format.
        echo "InMemory" > "$LEDGER_FLAVOR_MARKER"
        echo "Done downloading Mithril Snapshot (v2 marker set)"
    else
        echo "Mithril download exited $MITHRIL_RC (kept existing /node data)"
    fi
}

# Converts the latest ledger snapshot in /node/db to the UTxO-HD flavor the node is configured for
# (MITHRIL_UTXO_HD_FLAVOR must match "LedgerDB"."Backend" in the node config: LSM for V2LSM, InMemory for
# V2InMemory). Without it, a node configured for LSM finds no ledger snapshot it can use and replays the ledger
# from genesis. Runs on every start, also without a download, so an existing DB is converted once on upgrade.
# The marker records the flavor of the last conversion (or download); a DB without a marker comes from Mithril or
# from a node that ran the InMemory backend, which is the default before LSM.
convert_ledger_snapshot() {
    FLAVOR="${MITHRIL_UTXO_HD_FLAVOR:-LSM}"
    if [ ! -d /node/db/ledger ] || [ -z "$(ls -A /node/db/ledger 2>/dev/null)" ]; then
        # A node starting from an empty DB writes its own snapshots in the configured flavor.
        echo "No ledger snapshot in /node/db, nothing to convert"
        mkdir -p /node && echo "$FLAVOR" > "$LEDGER_FLAVOR_MARKER"
        return 0
    fi
    CURRENT="$(cat "$LEDGER_FLAVOR_MARKER" 2>/dev/null || echo InMemory)"
    if [ "$CURRENT" == "$FLAVOR" ]; then
        echo "Ledger snapshot is already in the $FLAVOR flavor"
        return 0
    fi
    if [ -z "$CARDANO_NODE_VERSION" ]; then
        echo "CARDANO_NODE_VERSION is not set: cannot pick the snapshot-converter for the $CURRENT -> $FLAVOR conversion"
        return 1
    fi
    echo "Converting the ledger snapshot from $CURRENT to $FLAVOR (snapshot-converter of cardano-node $CARDANO_NODE_VERSION)..."
    if mithril-client tools utxo-hd snapshot-converter --db-directory /node/db \
        --cardano-node-version "$CARDANO_NODE_VERSION" --utxo-hd-flavor "$FLAVOR" --commit; then
        echo "$FLAVOR" > "$LEDGER_FLAVOR_MARKER"
        echo "Ledger snapshot converted to $FLAVOR"
        return 0
    fi
    echo "Ledger snapshot conversion to $FLAVOR failed. The node would replay the ledger from genesis."
    echo "Fix the conversion, or set MITHRIL_UTXO_HD_FLAVOR=InMemory and \"Backend\": \"V2InMemory\" in the node config."
    return 1
}

LEDGER_FLAVOR_MARKER="/node/.ledger-utxo-hd-flavor"

echo $NETWORK
if [ "${MITHRIL_SYNC}" == "true" ]; then
    download_mithril_snapshot
fi

convert_ledger_snapshot || exit 1

exit