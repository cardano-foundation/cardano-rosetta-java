package org.cardanofoundation.rosetta.yaciindexer.compaction;

/**
 * Size of a table on disk (heap and TOAST, without indexes) and an estimate of its live data from PostgreSQL's
 * statistics (row count times average row width). Compact tables show a ratio of about 0.5 to 1.2: wide values are
 * compressed, so they take less space than the statistics' average width.
 */
public record TableSize(String table, long tableBytes, long estimatedLiveBytes) {

  /** Table size divided by estimated live data; 0 when there are no statistics yet. */
  public double bloatRatio() {
    return estimatedLiveBytes <= 0 ? 0 : (double) tableBytes / estimatedLiveBytes;
  }

}
