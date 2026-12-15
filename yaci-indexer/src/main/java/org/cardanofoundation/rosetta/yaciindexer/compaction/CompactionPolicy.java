package org.cardanofoundation.rosetta.yaciindexer.compaction;

import java.time.Instant;
import java.util.Locale;

import javax.annotation.Nullable;

/** Decides whether one table is compacted now. */
public final class CompactionPolicy {

  public record Decision(boolean compact, String reason) {

    static Decision compact(String reason) {
      return new Decision(true, reason);
    }

    static Decision skip(String reason) {
      return new Decision(false, reason);
    }
  }

  private CompactionPolicy() {
  }

  public static Decision decide(TableSize size, @Nullable Instant lastCompactedAt, Instant now,
                                CompactionSettings settings) {
    if (size.estimatedLiveBytes() <= 0) {
      return Decision.skip("no statistics");
    }
    if (size.tableBytes() < settings.minTableBytes()) {
      return Decision.skip("smaller than the minimum size");
    }
    String ratio = String.format(Locale.ROOT, "%.1fx its estimated live data", size.bloatRatio());
    if (size.bloatRatio() < settings.bloatThreshold()) {
      return Decision.skip(ratio + ", below the threshold");
    }
    if (lastCompactedAt != null && lastCompactedAt.plus(settings.minInterval()).isAfter(now)) {
      return Decision.skip(ratio + ", but compacted at " + lastCompactedAt);
    }
    return Decision.compact(ratio);
  }

}
