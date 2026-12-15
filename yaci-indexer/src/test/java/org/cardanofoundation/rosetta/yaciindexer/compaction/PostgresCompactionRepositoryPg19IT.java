package org.cardanofoundation.rosetta.yaciindexer.compaction;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the repository against a real PostgreSQL 19 (REPACK CONCURRENTLY does not exist before 19). Opt-in: set
 * COMPACTION_TEST_PG_URL, COMPACTION_TEST_PG_USER and COMPACTION_TEST_PG_PASSWORD, for example against the image of
 * docker/dockerfiles/postgres.
 */
@EnabledIfEnvironmentVariable(named = "COMPACTION_TEST_PG_URL", matches = ".+")
class PostgresCompactionRepositoryPg19IT {

  private static final String URL = System.getenv("COMPACTION_TEST_PG_URL");
  private static final String USER = System.getenv("COMPACTION_TEST_PG_USER");
  private static final String PASSWORD = System.getenv("COMPACTION_TEST_PG_PASSWORD");
  private static final String TABLE = "compaction_it";

  private JdbcTemplate jdbc;
  private PostgresCompactionRepository repository;

  @BeforeEach
  void setUp() {
    jdbc = new JdbcTemplate(new DriverManagerDataSource(URL, USER, PASSWORD));
    repository = new PostgresCompactionRepository(jdbc);
    jdbc.execute("DROP TABLE IF EXISTS " + TABLE);
    jdbc.execute("CREATE TABLE IF NOT EXISTS rosetta_compaction (table_name varchar(63) NOT NULL PRIMARY KEY, "
        + "last_compacted_at timestamptz NOT NULL, bytes_before bigint NOT NULL, bytes_after bigint NOT NULL)");
    jdbc.execute("DELETE FROM rosetta_compaction");
    // about 600 MB, then delete 90% the way pruning does
    jdbc.execute("CREATE TABLE " + TABLE + " (tx_hash text, output_index int, payload text, "
        + "PRIMARY KEY (tx_hash, output_index))");
    jdbc.execute("INSERT INTO " + TABLE + " SELECT md5(g::text) || md5((g + 1)::text), g % 4, repeat(md5(g::text), 8) "
        + "FROM generate_series(1, 1500000) g");
    jdbc.execute("DELETE FROM " + TABLE + " WHERE output_index <> 0 OR tx_hash < '1'");
    jdbc.execute("VACUUM " + TABLE);
  }

  @AfterEach
  void tearDown() {
    jdbc.execute("DROP TABLE IF EXISTS " + TABLE);
  }

  @Test
  void measuresTheBloatRepacksConcurrentlyAndRecordsTheResult() {
    repository.analyze(TABLE);
    TableSize before = repository.measure(TABLE).orElseThrow();
    long liveRows = jdbc.queryForObject("SELECT count(*) FROM " + TABLE, Long.class);

    repository.repackConcurrently(TABLE, Duration.ofSeconds(5));
    repository.analyze(TABLE);
    TableSize after = repository.measure(TABLE).orElseThrow();
    Instant at = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    repository.recordCompaction(TABLE, at, before.tableBytes(), after.tableBytes());

    System.out.printf(java.util.Locale.ROOT, "before %d MB (%.1fx), after %d MB (%.1fx), %d live rows%n",
        before.tableBytes() >> 20, before.bloatRatio(), after.tableBytes() >> 20, after.bloatRatio(), liveRows);
    assertThat(before.bloatRatio()).isGreaterThan(3);
    assertThat(after.bloatRatio()).isLessThan(1.5);
    assertThat(after.tableBytes()).isLessThan(before.tableBytes() / 3);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM " + TABLE, Long.class)).isEqualTo(liveRows);
    assertThat(repository.lastCompactedAt(TABLE)).contains(at);
    assertThat(repository.measure("no_such_table")).isEmpty();
  }

  @Test
  void aLongReaderMakesTheSwapTimeOutWithLockNotAvailableAndTheTableStaysIntact() throws Exception {
    long liveRows = jdbc.queryForObject("SELECT count(*) FROM " + TABLE, Long.class);
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Thread reader = Thread.startVirtualThread(() -> {
      try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD);
           Statement statement = connection.createStatement()) {
        connection.setAutoCommit(false);
        statement.execute("LOCK TABLE " + TABLE + " IN ACCESS SHARE MODE"); // like a long-running reader
        locked.countDown();
        release.await(2, TimeUnit.MINUTES);
        connection.rollback();
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
    });
    assertThat(locked.await(30, TimeUnit.SECONDS)).isTrue();

    try {
      assertThatThrownBy(() -> repository.repackConcurrently(TABLE, Duration.ofSeconds(2)))
          .isInstanceOf(CompactionRepository.LockNotAvailableException.class);
    } finally {
      release.countDown();
      reader.join();
    }

    assertThat(jdbc.queryForObject("SELECT count(*) FROM " + TABLE, Long.class)).isEqualTo(liveRows);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_replication_slots", Integer.class)).isZero();
    // the next attempt works once the reader is gone
    repository.repackConcurrently(TABLE, Duration.ofSeconds(5));
  }

}
