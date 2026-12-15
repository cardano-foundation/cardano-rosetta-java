---
sidebar_position: 6
title: UTxO-HD Ledger Backend
description: How the Cardano node keeps its ledger state (LSM on disk or in memory) and how the ledger snapshot is converted
---

# UTxO-HD Ledger Backend

Since UTxO-HD, cardano-node can keep the UTxO set of its ledger state either in memory or on disk in an LSM tree. The backend is set in the node config (`config/node/<network>/config.json`):

```json
"LedgerDB": {
  "Backend": "V2LSM",
  ...
}
```

| Backend | Where the UTxO set lives | Node memory on mainnet (cardano-node 11.2) |
|---|---|---|
| `V2LSM` (default here) | on disk, in an LSM tree under `<node db>/lsm` | at least 8 GB |
| `V2InMemory` | in memory | about 24 GB |

LSM is slower per lookup than the in-memory backend, so it needs a fast SSD. The figures are from the cardano-node 11.2.4 release notes. The 8 GB is stated as a minimum, pending confirmation.

## Ledger snapshot conversion

The node starts from its latest ledger snapshot, and that snapshot is stored in the backend's own format. A node configured for `V2LSM` cannot use an `InMemory` snapshot, and without a usable snapshot it replays the ledger from genesis, which takes many hours on mainnet.

A Mithril snapshot always restores the ledger state in the `InMemory` format. So before the node starts, the Mithril step (the `mithril` service in Docker Compose, the `mithril-download` init container in Kubernetes) converts the latest ledger snapshot to `MITHRIL_UTXO_HD_FLAVOR` (Helm: `global.mithril.utxoHdFlavor`):

- **after a Mithril download**, from `InMemory` to the configured flavor;
- **on the first start after upgrading** an existing node DB that ran the in-memory backend;
- **after switching back** to `InMemory`.

It runs `mithril-client tools utxo-hd snapshot-converter --utxo-hd-flavor <flavor> --commit`, which downloads the `snapshot-converter` of the configured `CARDANO_NODE_VERSION` (internet access needed, `x86_64` Linux only). The flavor of the last conversion is recorded in `<node dir>/.ledger-utxo-hd-flavor`, so later starts skip the conversion. If the conversion fails, the Mithril step exits with an error and the node does not start, instead of replaying the ledger from genesis.

`MITHRIL_UTXO_HD_FLAVOR` must match the node config: `LSM` for `V2LSM`, `InMemory` for `V2InMemory`.

## Docker and Kubernetes: seccomp

LSM does its disk I/O, and the conversion its work, with `io_uring`, whose system calls the default seccomp profiles of Docker and container runtimes block. The `cardano-node` and `mithril` services therefore run with `seccomp=unconfined` (Docker Compose `security_opt`, Kubernetes `seccompProfile: Unconfined`). If your security policy does not allow that, use a custom seccomp profile that allows `io_uring_setup`, `io_uring_enter` and `io_uring_register`, or stay on the `V2InMemory` backend.

## Switching back to the in-memory backend

1. Set `"Backend": "V2InMemory"` in the node config. In Kubernetes the config is baked into the node image, so this needs a rebuilt image.
2. Set `MITHRIL_UTXO_HD_FLAVOR=InMemory` (Helm: `global.mithril.utxoHdFlavor: "InMemory"`).
3. Restart: the Mithril step converts the ledger snapshot back before the node starts.

Give the node enough memory for the in-memory backend before switching back.
