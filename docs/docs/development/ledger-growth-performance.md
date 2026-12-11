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

## Options, most to least lucrative

| # | Option | PR | Target |
| --- | --- | --- | --- |
| 1 | Compact `address_utxo`/`tx_input` once after the first pruning catch-up (docs) | #943 | 3.0.0 |
| 2 | Drop the duplicate transaction index | #939 | 3.0.0 |
| 3 | Rosetta-owned current balance per address: `/account/balance` in O(tokens), bootstrapped from the UTxO set, no genesis replay | #940 | 4.0.0 |
| 4 | Unspent-only UTxO table for `/account/coins`: yaci-store 3.x ships `address_utxo_unspent` (`store.utxo.unspent-table-enabled`), so adopt it with the yaci-store 3 upgrade instead of building our own | — | 4.0.0 |
| 5 | Rosetta-owned address → transaction index for search by address | #941 | 4.0.0 |
| 6 | In-memory cache for immutable (deeper than k = 2160) `/block` results | #942 | 3.x / 4.0.0 |
| 7 | Leios readiness: grace window and history tables (below) | this note | 4.0.0 |
| 8 | Balance snapshots older than the grace window | not pursued | — |

Options 3 and 5 share one mechanism, kept entirely in Rosetta's indexer (no yaci-store core change): after each
yaci-store commit, the committed slot range is applied in SQL from `address_utxo` and `tx_input`, in its own
transaction (an error cannot fail a block commit), with a watermark for idempotence and a journal for rollback.

## Leios: what changes

Leios raises throughput mainly by carrying many more transactions per chain block (in the current Linear Leios
design the block rate stays, and endorser blocks add capacity). How yaci-store will number and attribute those
transactions is still open; assuming transactions per indexed block go up, two consequences follow:

- **The grace window becomes the dominant size.** `REMOVE_SPENT_UTXOS_LAST_BLOCKS_GRACE_COUNT` counts blocks. With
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
