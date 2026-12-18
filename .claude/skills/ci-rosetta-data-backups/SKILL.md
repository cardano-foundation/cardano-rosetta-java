---
name: ci-rosetta-data-backups
description: Compressed backups of pre-synced cardano-rosetta-java CI test data, sql_data per Rosetta major line and node_data per Cardano node minor line. Use when compressing, decompressing, naming or checking sql_data or node_data backups on test machines.
---

# Rosetta Data Backups

Keep compressed recovery points of synced data so test machines start near the tip without a Mithril snapshot or a full resync.

## Why

- Rosetta database data changes only on major lines: one backup per line, `2.x` and `3.x`.
- Cardano node data changes with the node minor version: one backup per minor, `11.1.x` and `11.2.x`.

## Naming

Paths follow `/opt/<project>/<network>/`, e.g. `/opt/cardano-rosetta-java/mainnet/`.

| Active | Backup |
|---|---|
| `sql_data` | `sql_data.bak-2.x.tar.zst`, `sql_data.bak-3.x.tar.zst` |
| `node_data` | `node_data.bak-11.1.x.tar.zst`, `node_data.bak-11.2.x.tar.zst` |

`x` is literal: one backup covers every patch of that minor. Active names stay `sql_data` and `node_data` because `DB_PATH` and `CARDANO_NODE_DIR` point at them. Only the compressed form exists.

## Compress

Stop the database first and run in `tmux`.

```bash
sudo tar -C <dir> -I "zstd -3 -T4 -q" -cf <dir>/<name>.tar.zst <name>
```

Confirm with `zstd -t <archive>` before deleting the source directory. Never touch the active `sql_data` or `node_data`.

## Decompress

```bash
sudo tar -C <dir> -I "zstd -d -T0 -q" -xf <dir>/<name>.tar.zst
```

List contents with `zstd -d -c <archive> | tar -t`.

## Workflow

The reusable `.github/workflows/backup-presynced-data.yaml` workflow runs this backup on a host. It takes `runner`, `expected_host`, `data_root`, `backup_root`, `rosetta_version` and `cardano_node_version`, and calls `backup_presynced_compose_data` from `.github/scripts/release_test_backup.sh`. The stack must be stopped; the workflow writes the same `sql_data.bak-<major>.tar.zst` and `node_data.bak-<minor>.tar.zst` archives from the active directories.
