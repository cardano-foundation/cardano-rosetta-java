-- Last online compaction (REPACK CONCURRENTLY) per table, written by TableCompactionService (COMPACTION_ENABLED).
CREATE TABLE IF NOT EXISTS rosetta_compaction
(
    table_name        varchar(63) NOT NULL PRIMARY KEY,
    last_compacted_at timestamptz NOT NULL,
    bytes_before      bigint      NOT NULL,
    bytes_after       bigint      NOT NULL
);
