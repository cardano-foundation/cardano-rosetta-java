---
sidebar_position: 9
title: Ledger Growth and Performance (design note)
description: What grows on a pruned mainnet deployment, what slows Rosetta down, and the options ranked
---

# Ledger Growth and Performance

Design note from the ledger-growth performance spike (December 2026). It records what was measured on a pruned
mainnet deployment, which query patterns degrade as Cardano grows (and as Leios raises throughput), and the
options, ranked. Each option is a separate draft PR labelled `Spike`.

## What was measured

Mainnet at tip (block 14,314,405), `REMOVE_SPENT_UTXOS=true`, grace window 129,600 blocks (about 30 days),
mid-level hardware profile.

**The unspent UTxO set is not what grows.** Over 30.3 days, 2.17M outputs were created and 2.28M spent: the set
shrank by about 105k, to about 10.6M unspent outputs. About 80% of them are older than a year, about 40% hold less
than 2 ADA and about 40% carry native assets. This is old, permanent, roughly flat mass.

**What does hurt:**

| Problem | Evidence | Grows with |
| --- | --- | --- |
| Empty space left by the first pruning catch-up | `address_utxo`: 14.3M live rows in 145 GB + 93 GB of indexes; `tx_input`: 2.3M rows in 46 + 25 GB | one-off |
| Per-address answers cost one row lookup per UTxO | `/account/balance` SQL for an address with 221k UTxOs: 16.3 s | UTxOs per address |
| Address history assembled from the two largest tables | search by address: 43 req/s, p95 833 ms (2.1.0 baseline), the weakest endpoint | outputs per address |
| Tables that are never pruned | `transaction`: 128M rows, 163 GB; `block`, `transaction_size` | every transaction, forever |
| Redundant indexes | an 11 GB exact duplicate of `transaction_pkey` | every transaction |
| API-side cost of loading many UTxOs | `/account/coins` for 221k UTxOs: SQL 0.87 s, endpoint 11.4 s (38 MB response); about 47% of API CPU in Hibernate deep-copying each UTxO's JSON `amounts` through Java serialization | UTxOs per address |

## Options, most to least lucrative

Pruned deployments (`REMOVE_SPENT_UTXOS=true`) are the main target: clients that build transactions and need current state.

| # | Option | PR | Pruning | Measured / expected | Target |
| --- | --- | --- | --- | --- | --- |
| 1 | Compact `address_utxo`/`tx_input` once after the first pruning catch-up (docs) | #943 | on | **measured**: −334 GB; heavy balance SQL 16.3 s → 0.87 s; balance p95 (1k–10k UTxOs) 7.2 → 3.7 s | 3.0.0 |
| 2 | Stop the JSON deep copy on read-only entities (`@Immutable`) | #946 | both | expected about −40% on UTxO-heavy requests | 3.0.0 |
| 3 | Cheap wins: peers cache, log levels, open-in-view off, IN-list padding | #947 | both | expected: `/network/status` throughput | 3.0.0 |
| 4 | Drop the duplicate transaction index | #939 | both | **measured**: −11 GB, same plans | 3.0.0 |
| 5 | Rosetta-owned current balance per address, bootstrapped from the UTxO set | #940 | on (main) | **measured**: heavy balance 10.7 s → 15 ms; 0 mismatches on 1,007 addresses | 4.0.0 |
| 6 | Rosetta-owned unspent outputs per address for `/account/coins` (stacked on #940; offline rebuild and verify scripts) | #945 | on (main) | expected: 1k–10k UTxOs under 1 s; ≥100k bounded by response size | 4.0.0 |
| 7 | In-memory cache for immutable (deeper than k = 2160) `/block` results | #942 | both | only if traffic re-reads blocks | 3.x / 4.0.0 |
| 8 | Rosetta-owned address → transaction index | #941 | **off** | for full-history deployments only | 4.0.0 |
| 9 | Leios readiness: grace window and history tables (below) | this note | on | estimate below | 4.0.0 |
| — | Exact `(tx_hash, output_index)` input lookups for `/block` | dropped | both | measured: 1.7× rows for inputs, about 40% extra rows overall on the largest blocks; small after #2 | — |
| — | Balance snapshots older than the grace window | not pursued | — | — | — |

yaci-store 3.x ships an optional `address_utxo_unspent` table (`store.utxo.unspent-table-enabled`). After the yaci-store 3 upgrade, #945 could read it instead of maintaining its own table.

Options 3 and 5 share one mechanism, kept entirely in Rosetta's indexer (no yaci-store core change): after each
yaci-store commit, the committed slot range is applied in SQL from `address_utxo` and `tx_input`, in its own
transaction (an error cannot fail a block commit), with a watermark for idempotence and a journal for rollback.

## Leios: what changes

Leios raises throughput mainly by carrying many more transactions per chain block (in the current Linear Leios
design the block rate stays, and endorser blocks add capacity). How yaci-store will number and attribute those
transactions is still open; assuming transactions per indexed block go up, two consequences follow:

- **Today the grace window is a minor part.** On mainnet, spent outputs kept for the window are about 2.3M of
  `address_utxo`'s 13M rows (about 17%), and after compaction `tx_input` lookups are served from memory. Shrinking
  the window today would save a few GB, not latency.
- **The grace window becomes the dominant size.** At 10× the transactions per block, the same window would hold
  about 23M spent outputs against about 10.6M unspent ones. `REMOVE_SPENT_UTXOS_LAST_BLOCKS_GRACE_COUNT` counts blocks. With
  more transactions per block, the same 129,600 blocks hold many times more spent outputs, and `address_utxo` /
  `tx_input` grow with throughput even though the unspent set does not. Proposal: express the grace window as a
  duration, and revisit the 30-day default; rollback safety needs only k = 2160 blocks, the rest serves historical
  queries.
- **Never-pruned tables grow faster.** `transaction`, `block` and `transaction_size` keep every record. Cheap,
  Rosetta-side levers: drop redundant indexes (#939), and `ALTER TABLE … SET (toast_compression = lz4)` for the
  JSONB-heavy `transaction` rows (affects new rows only). Partitioning would need yaci-store core changes and is
  out of scope here.

## Not pursued: balances beyond the grace window

Pruning removes only spent outputs, so current balances are always exact. Balances at a block older than
`oldest_block_identifier`, and address history before it, are incomplete. Epoch-boundary balance snapshots could
restore them, at the cost of millions of addresses per epoch. No current use case needs this; revisit if one appears.
