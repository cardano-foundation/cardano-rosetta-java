-- Verifies the Rosetta-owned account tables against address_utxo / tx_input in one REPEATABLE READ snapshot.
-- Expect 0 mismatches everywhere. Read-only in effect (temp table, ends with ROLLBACK).
-- Checks 1,000 random addresses, plus the addresses of a file (one per line) when given:
--   psql -v addresses=/path/to/addresses.txt -f verify-rosetta-account-tables.sql
-- Run it while the indexer is idle between blocks, or expect a mismatch only for an address touched by a block
-- that arrived during the check (the aggregate catches up on the next commit).
BEGIN ISOLATION LEVEL REPEATABLE READ;
CREATE TEMP TABLE addrs(address varchar(500)) ON COMMIT DROP;
\if :{?addresses}
\copy addrs from :'addresses'
\endif
INSERT INTO addrs SELECT owner_addr FROM (SELECT owner_addr FROM address_utxo TABLESAMPLE SYSTEM (0.05) WHERE owner_addr IS NOT NULL LIMIT 1000) s;
SELECT last_block, journal_from_block FROM rosetta_address_balance_state;
-- :blk = last_block and a block 1000 below it (inside the journal)
SELECT b.label, count(x.address) AS mismatches, count(DISTINCT x.address) AS addresses_affected
FROM (SELECT 'tip' label, last_block blk FROM rosetta_address_balance_state
      UNION ALL SELECT 'tip-1000', last_block - 1000 FROM rosetta_address_balance_state) b
LEFT JOIN LATERAL (
  WITH utxo AS (
    SELECT u.owner_addr address, a->>'unit' unit, sum((a->>'quantity')::numeric) q
    FROM address_utxo u CROSS JOIN LATERAL jsonb_array_elements(u.amounts) a
    WHERE u.owner_addr IN (SELECT DISTINCT address FROM addrs) AND u.block <= b.blk
      AND NOT EXISTS (SELECT 1 FROM tx_input i WHERE i.tx_hash = u.tx_hash AND i.output_index = u.output_index AND i.spent_at_block <= b.blk)
    GROUP BY 1, 2 HAVING sum((a->>'quantity')::numeric) <> 0),
  agg AS (
    SELECT coalesce(c.address, d.address) address, coalesce(c.unit, d.unit) unit, coalesce(c.quantity, 0) - coalesce(d.delta, 0) q
    FROM (SELECT * FROM rosetta_address_balance WHERE address IN (SELECT DISTINCT address FROM addrs)) c
    FULL JOIN (SELECT address, unit, sum(delta) delta FROM rosetta_address_balance_delta
               WHERE address IN (SELECT DISTINCT address FROM addrs) AND block > b.blk GROUP BY 1, 2) d
      ON d.address = c.address AND d.unit = c.unit)
  SELECT coalesce(u.address, g.address) address FROM utxo u FULL JOIN (SELECT * FROM agg WHERE q <> 0) g
    ON g.address = u.address AND g.unit = u.unit
  WHERE u.q IS DISTINCT FROM g.q) x ON true
GROUP BY b.label;
-- Unspent outputs: rosetta_utxo_unspent vs address_utxo minus tx_input, at the aggregate's last_block.
SELECT count(*) AS coin_mismatches, count(DISTINCT address) AS coin_addresses_affected FROM (
  WITH st AS (SELECT last_block blk FROM rosetta_address_balance_state),
  utxo AS (SELECT u.owner_addr address, u.tx_hash, u.output_index FROM address_utxo u, st
           WHERE u.owner_addr IN (SELECT DISTINCT address FROM addrs) AND u.block <= st.blk AND u.amounts IS NOT NULL
             AND NOT EXISTS (SELECT 1 FROM tx_input i WHERE i.tx_hash = u.tx_hash AND i.output_index = u.output_index
                             AND i.spent_at_block <= st.blk)),
  agg AS (SELECT owner_addr address, tx_hash, output_index FROM rosetta_utxo_unspent
          WHERE owner_addr IN (SELECT DISTINCT address FROM addrs))
  SELECT coalesce(u.address, g.address) address FROM utxo u
  FULL JOIN agg g ON g.address = u.address AND g.tx_hash = u.tx_hash AND g.output_index = u.output_index
  WHERE u.tx_hash IS NULL OR g.tx_hash IS NULL) x;
SELECT count(DISTINCT address) AS addresses_checked FROM addrs;
ROLLBACK;
