-- See the PostgreSQL migration of the same version: block_number is indexed for the range delete of a rollback.
CREATE INDEX IF NOT EXISTS idx_transaction_size_block_number ON transaction_size (block_number);
