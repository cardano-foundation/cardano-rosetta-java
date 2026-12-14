-- Rebuilds the Rosetta-owned account tables from address_utxo / tx_input, like refreshing a materialized view:
--   rosetta_address_balance        current balance per (address, unit)      -> /account/balance
--   rosetta_utxo_unspent           unspent outputs per address               -> /account/coins
--   rosetta_address_balance_delta  per-slot balance changes (starts empty)   -> balances at past blocks
--   rosetta_utxo_spent_journal     recently spent outputs (starts empty)     -> rollback
--
-- The snapshot is taken :depth blocks below the tip (default 2160 = k), a block no rollback can reach. After the
-- script commits, the indexer (BALANCE_AGGREGATE_ENABLED=true) applies the blocks above the snapshot on its next
-- commit. It is the same SQL as AddressBalanceAggregate's bootstrap; run it instead of the in-indexer bootstrap
-- when you want to control when the load happens (e.g. right after a resync or a VACUUM FULL).
--
-- Usage (indexer may keep running; stopping it avoids competing for I/O):
--   psql -v depth=2160 -f rebuild-rosetta-account-tables.sql
-- Mainnet (Dec 2026, after compaction): about 11 min for the balances, 19.3M rows, 9 GB.

\set ON_ERROR_STOP on
\if :{?depth}
\else
  \set depth 2160
\endif
\timing on

BEGIN;

SELECT number AS snapshot_block, slot AS snapshot_slot
FROM block WHERE number = (SELECT max(number) FROM block) - :depth
\gset

\echo Snapshot at block :snapshot_block, slot :snapshot_slot

TRUNCATE rosetta_address_balance, rosetta_address_balance_delta, rosetta_utxo_unspent, rosetta_utxo_spent_journal;
DELETE FROM rosetta_address_balance_state;

INSERT INTO rosetta_address_balance (address, unit, quantity)
SELECT u.owner_addr, a->>'unit', sum((a->>'quantity')::numeric)
FROM address_utxo u CROSS JOIN LATERAL jsonb_array_elements(u.amounts) a
WHERE u.slot <= :snapshot_slot AND u.owner_addr IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM tx_input i
                  WHERE i.tx_hash = u.tx_hash AND i.output_index = u.output_index AND i.spent_at_slot <= :snapshot_slot)
GROUP BY u.owner_addr, a->>'unit'
HAVING sum((a->>'quantity')::numeric) <> 0;

INSERT INTO rosetta_utxo_unspent (owner_addr, tx_hash, output_index, slot, amounts)
SELECT u.owner_addr, u.tx_hash, u.output_index, u.slot, u.amounts
FROM address_utxo u
WHERE u.slot <= :snapshot_slot AND u.owner_addr IS NOT NULL AND u.amounts IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM tx_input i
                  WHERE i.tx_hash = u.tx_hash AND i.output_index = u.output_index AND i.spent_at_slot <= :snapshot_slot);

INSERT INTO rosetta_address_balance_state (id, last_slot, last_block, journal_from_slot, journal_from_block, updated_at)
VALUES (1, :snapshot_slot, :snapshot_block, :snapshot_slot, :snapshot_block, now());

COMMIT;

ANALYZE rosetta_address_balance;
ANALYZE rosetta_utxo_unspent;
