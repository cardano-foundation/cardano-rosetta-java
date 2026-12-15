-- One row per transaction (mainnet: about 125M rows), never pruned. Lookups are by tx_hash, equality only, so a hash
-- index (a 4-byte hash code per row) replaces a B-tree primary key on the 64-character hash; the indexer is the only
-- writer and saves by id, so uniqueness does not need a constraint. block_number is BRIN-indexed by V1.0_2100_0 for
-- the range delete of a rollback.
CREATE TABLE IF NOT EXISTS transaction_size (
    tx_hash TEXT NOT NULL,
    block_number BIGINT NOT NULL,
    size INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_transaction_size_tx_hash ON transaction_size USING hash (tx_hash);
