package org.cardanofoundation.rosetta.yaciindexer.compaction;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.bloxbean.cardano.yaci.store.core.service.SyncStatusService;

import org.cardanofoundation.rosetta.yaciindexer.indexes.IndexLifecycleState;
import org.cardanofoundation.rosetta.yaciindexer.indexes.IndexService;

/**
 * Compacts tables that spent-UTxO pruning has left mostly empty, online, with PostgreSQL 19's
 * {@code REPACK (CONCURRENTLY)}. Autovacuum makes deleted space reusable inside a table but never returns it to the
 * disk; after a large one-time delete (the first pruning run on a full-history database) a table can be ten times
 * larger than its live data. Opt-in ({@code COMPACTION_ENABLED}).
 *
 * <p>Runs only at tip and after the Rosetta indexes are built (a concurrent DDL can make REPACK fail), one table at a
 * time, inside the optional daily window. Needs free disk for a copy of the table's live data and its indexes; the job
 * logs the size before it starts.</p>
 */
@Slf4j
@Component
@Profile("!h2 & !h2-testdata & !test-integration")
@ConditionalOnProperty(value = "rosetta.compaction.enabled", havingValue = "true")
@RequiredArgsConstructor
public class TableCompactionService {

  public enum Action { COMPACTED, SKIPPED, LOCK_TIMEOUT, FAILED }

  public record Result(String table, Action action, String reason) {
  }

  private final CompactionRepository compactionRepository;
  private final CompactionSettings settings;
  private final SyncStatusService syncStatusService;
  private final IndexService indexService;

  @Setter(AccessLevel.PACKAGE)
  private Clock clock = Clock.systemUTC();

  private final AtomicBoolean running = new AtomicBoolean(false);

  @Scheduled(fixedDelayString = "${rosetta.compaction.check-interval-seconds:3600}",
      initialDelayString = "${rosetta.compaction.initial-delay-seconds:600}", timeUnit = TimeUnit.SECONDS)
  public void onSchedule() {
    Thread.startVirtualThread(this::checkTables);
  }

  /** One pass over the configured tables; empty when the pass did not start. */
  List<Result> checkTables() {
    if (!running.compareAndSet(false, true)) {
      log.info("[compaction] A pass is already running, skipping this check");
      return List.of();
    }
    try {
      if (!syncStatusService.getSyncStatus().synced()) {
        log.debug("[compaction] Not at tip yet, skipping");
        return List.of();
      }
      if (indexService.getState() != IndexLifecycleState.READY) {
        log.debug("[compaction] Rosetta indexes not ready ({}), skipping", indexService.getState());
        return List.of();
      }
      List<Result> results = new ArrayList<>();
      for (String table : settings.tables()) {
        if (!settings.isInsideWindow(LocalTime.now(clock))) {
          log.info("[compaction] Outside the window {}-{} UTC, stopping this pass", settings.windowStart(),
              settings.windowEnd());
          break;
        }
        results.add(checkTable(table));
      }
      return results;
    } finally {
      running.set(false);
    }
  }

  private Result checkTable(String table) {
    try {
      compactionRepository.analyze(table);
      TableSize size = compactionRepository.measure(table).orElse(null);
      if (size == null) {
        return skipped(table, "table not found");
      }
      Instant now = clock.instant();
      CompactionPolicy.Decision decision = CompactionPolicy.decide(size,
          compactionRepository.lastCompactedAt(table).orElse(null), now, settings);
      if (!decision.compact()) {
        return skipped(table, decision.reason());
      }

      log.info("[compaction] {}: {} on disk, {}; REPACK (CONCURRENTLY) needs free disk for about {} plus its indexes",
          table, mb(size.tableBytes()), decision.reason(), mb(size.estimatedLiveBytes()));
      long started = System.currentTimeMillis();
      compactionRepository.repackConcurrently(table, settings.lockTimeout());
      long after = compactionRepository.measure(table).map(TableSize::tableBytes).orElse(0L);
      compactionRepository.recordCompaction(table, clock.instant(), size.tableBytes(), after);
      log.info("[compaction] {}: {} -> {} in {} s", table, mb(size.tableBytes()), mb(after),
          (System.currentTimeMillis() - started) / 1000);

      return new Result(table, Action.COMPACTED, decision.reason());
    } catch (CompactionRepository.LockNotAvailableException e) {
      log.warn("[compaction] {}: {}, retrying at the next check", table, e.getMessage());
      return new Result(table, Action.LOCK_TIMEOUT, e.getMessage());
    } catch (RuntimeException e) {
      log.error("[compaction] {}: failed", table, e);
      return new Result(table, Action.FAILED, String.valueOf(e.getMessage()));
    }
  }

  private static Result skipped(String table, String reason) {
    log.debug("[compaction] {}: skipped, {}", table, reason);
    return new Result(table, Action.SKIPPED, reason);
  }

  private static String mb(long bytes) {
    return (bytes / (1024 * 1024)) + " MB";
  }

}
