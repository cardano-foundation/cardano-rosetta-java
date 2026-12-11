-- idx_transaction_hash_values_join was a plain btree on transaction(tx_hash), the same key as
-- transaction_pkey, so every lookup it served is served by the primary key. It is no longer in
-- db-indexes.yaml; drop it from existing databases (about 11 GB on mainnet).
DROP INDEX IF EXISTS idx_transaction_hash_values_join;
