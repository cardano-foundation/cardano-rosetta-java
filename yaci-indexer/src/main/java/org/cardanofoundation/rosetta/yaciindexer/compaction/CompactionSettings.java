package org.cardanofoundation.rosetta.yaciindexer.compaction;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

/**
 * @param tables       tables to check, plain lower-case identifiers
 * @param bloatThreshold compact when the table is this many times larger than its estimated live data
 * @param minTableBytes  smaller tables are never compacted
 * @param minInterval    at least this long between two compactions of the same table
 * @param windowStart    start of the daily window (UTC), or null for any time
 * @param windowEnd      end of the daily window (UTC), or null for any time; may be before the start (over midnight)
 * @param lockTimeout    how long the final swap may wait for its lock before the run is given up and retried later
 */
public record CompactionSettings(List<String> tables,
                                 double bloatThreshold,
                                 long minTableBytes,
                                 Duration minInterval,
                                 @Nullable LocalTime windowStart,
                                 @Nullable LocalTime windowEnd,
                                 Duration lockTimeout) {

  private static final Pattern IDENTIFIER = Pattern.compile("[a-z_][a-z0-9_]{0,62}");

  public CompactionSettings {
    tables.forEach(table -> {
      if (!IDENTIFIER.matcher(table).matches()) {
        throw new IllegalArgumentException("Not a plain table name: " + table);
      }
    });
    tables = List.copyOf(tables);
  }

  /** {@code "02:00-05:00"} (UTC), or blank for no window. */
  public static LocalTime[] parseWindow(@Nullable String window) {
    if (window == null || window.isBlank()) {
      return new LocalTime[] {null, null};
    }
    String[] parts = window.trim().split("-");
    if (parts.length != 2) {
      throw new IllegalArgumentException("Window must look like 02:00-05:00, was: " + window);
    }
    return new LocalTime[] {LocalTime.parse(parts[0].trim()), LocalTime.parse(parts[1].trim())};
  }

  public boolean isInsideWindow(LocalTime nowUtc) {
    if (windowStart == null || windowEnd == null) {
      return true;
    }
    return windowStart.isBefore(windowEnd)
        ? !nowUtc.isBefore(windowStart) && nowUtc.isBefore(windowEnd)
        : !nowUtc.isBefore(windowStart) || nowUtc.isBefore(windowEnd);
  }

}
