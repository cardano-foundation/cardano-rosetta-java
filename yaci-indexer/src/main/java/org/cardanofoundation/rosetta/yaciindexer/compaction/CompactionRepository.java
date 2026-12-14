package org.cardanofoundation.rosetta.yaciindexer.compaction;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** Database side of the compaction job. */
public interface CompactionRepository {

  /** Refreshes the table's statistics, which can be stale right after a large pruning delete. */
  void analyze(String table);

  Optional<TableSize> measure(String table);

  Optional<Instant> lastCompactedAt(String table);

  /**
   * {@code REPACK (CONCURRENTLY)}: reads and writes continue during the copy; the final swap waits at most
   * {@code lockTimeout} for its lock.
   *
   * @throws LockNotAvailableException when the swap lock was not granted in time
   */
  void repackConcurrently(String table, Duration lockTimeout);

  void recordCompaction(String table, Instant at, long bytesBefore, long bytesAfter);

  class LockNotAvailableException extends RuntimeException {

    public LockNotAvailableException(String message, Throwable cause) {
      super(message, cause);
    }
  }

}
