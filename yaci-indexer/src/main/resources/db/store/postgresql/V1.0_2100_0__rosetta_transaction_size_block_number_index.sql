-- Index block_number for the range delete of a rollback (CustomTransactionSizeStore.handleRollbackEvent). Rows are
-- inserted block by block, so the table is in block order (mainnet: correlation 0.9999998) and a BRIN index of a few
-- kilobytes is enough, where a B-tree would take gigabytes. Mainnet: about 15 s to build on 125M rows. Works on an
-- existing database: no resync needed.
CREATE INDEX IF NOT EXISTS idx_transaction_size_block_number ON transaction_size USING brin (block_number);
