package org.cardanofoundation.rosetta.yaciindexer.compaction;

import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!h2 & !h2-testdata & !test-integration")
@ConditionalOnProperty(value = "rosetta.compaction.enabled", havingValue = "true")
@RequiredArgsConstructor
public class PostgresCompactionRepository implements CompactionRepository {

  /** PostgreSQL SQLSTATE lock_not_available, raised when lock_timeout expires. */
  static final String LOCK_NOT_AVAILABLE = "55P03";

  /**
   * Heap and TOAST size (no indexes) against row count times average row width plus the tuple header and line
   * pointer (about 28 bytes).
   */
  private static final String MEASURE_SQL = """
      SELECT pg_table_size(c.oid) AS table_bytes,
             COALESCE(GREATEST(c.reltuples, 0) * ((SELECT sum(s.avg_width) FROM pg_stats s
                                                   WHERE s.schemaname = n.nspname AND s.tablename = c.relname) + 28),
                      0)::bigint AS live_bytes
      FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
      WHERE n.nspname = current_schema() AND c.relname = ? AND c.relkind = 'r'
      """;

  private final JdbcTemplate jdbcTemplate;

  @Override
  public void analyze(String table) {
    jdbcTemplate.execute("ANALYZE " + quote(table));
  }

  @Override
  public Optional<TableSize> measure(String table) {
    return jdbcTemplate.query(MEASURE_SQL,
        (rs, rowNum) -> new TableSize(table, rs.getLong("table_bytes"), rs.getLong("live_bytes")), table)
        .stream().findFirst();
  }

  @Override
  public Optional<Instant> lastCompactedAt(String table) {
    return jdbcTemplate.query("SELECT last_compacted_at FROM rosetta_compaction WHERE table_name = ?",
        (rs, rowNum) -> rs.getTimestamp(1).toInstant(), table).stream().findFirst();
  }

  /** REPACK (CONCURRENTLY) cannot run inside a transaction block, so this uses its own autocommit statement. */
  @Override
  public void repackConcurrently(String table, Duration lockTimeout) {
    jdbcTemplate.execute((ConnectionCallback<Void>) connection -> {
      boolean autoCommit = connection.getAutoCommit();
      connection.setAutoCommit(true);
      try (Statement statement = connection.createStatement()) {
        statement.execute("SET lock_timeout = " + lockTimeout.toMillis());
        try {
          statement.execute("REPACK (CONCURRENTLY) " + quote(table));
        } finally {
          statement.execute("RESET lock_timeout");
        }
      } catch (SQLException e) {
        if (LOCK_NOT_AVAILABLE.equals(e.getSQLState())) {
          throw new LockNotAvailableException("Lock on " + table + " not granted within " + lockTimeout, e);
        }
        throw e;
      } finally {
        connection.setAutoCommit(autoCommit);
      }
      return null;
    });
  }

  @Override
  public void recordCompaction(String table, Instant at, long bytesBefore, long bytesAfter) {
    jdbcTemplate.update("""
        INSERT INTO rosetta_compaction (table_name, last_compacted_at, bytes_before, bytes_after)
        VALUES (?, ?, ?, ?)
        ON CONFLICT (table_name) DO UPDATE
          SET last_compacted_at = EXCLUDED.last_compacted_at,
              bytes_before = EXCLUDED.bytes_before,
              bytes_after = EXCLUDED.bytes_after
        """, table, Timestamp.from(at), bytesBefore, bytesAfter);
  }

  /** Table names are validated as plain identifiers by {@link CompactionSettings}. */
  private static String quote(String table) {
    return '"' + table + '"';
  }

}
