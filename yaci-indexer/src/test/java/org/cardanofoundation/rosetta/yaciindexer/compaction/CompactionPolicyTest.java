package org.cardanofoundation.rosetta.yaciindexer.compaction;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompactionPolicyTest {

  private static final long GB = 1024L * 1024 * 1024;
  private static final Instant NOW = Instant.parse("2026-12-14T03:00:00Z");

  private static CompactionSettings settings(LocalTime windowStart, LocalTime windowEnd) {
    return new CompactionSettings(List.of("address_utxo", "tx_input"), 3, GB, Duration.ofDays(7), windowStart,
        windowEnd, Duration.ofSeconds(5));
  }

  private static final CompactionSettings SETTINGS = settings(null, null);

  @Nested
  class Decide {

    @Test
    void aTableFourteenTimesItsLiveDataIsCompacted() {
      // mainnet address_utxo after the first pruning run: 238 GB for about 17 GB estimated live data
      var decision = CompactionPolicy.decide(new TableSize("address_utxo", 238 * GB, 17 * GB), null, NOW, SETTINGS);

      assertThat(decision.compact()).isTrue();
      assertThat(decision.reason()).startsWith("14.0x");
    }

    @Test
    void aCompactTableIsSkipped() {
      // mainnet address_utxo after VACUUM FULL: 10 GB for about 16 GB estimated (compressed JSON)
      var decision = CompactionPolicy.decide(new TableSize("address_utxo", 10 * GB, 16 * GB), null, NOW, SETTINGS);

      assertThat(decision.compact()).isFalse();
      assertThat(decision.reason()).contains("below the threshold");
    }

    @Test
    void justAboveTheThresholdIsCompactedJustBelowIsNot() {
      assertThat(CompactionPolicy.decide(new TableSize("t", 30 * GB, 10 * GB), null, NOW, SETTINGS).compact()).isTrue();
      assertThat(CompactionPolicy.decide(new TableSize("t", 29 * GB, 10 * GB), null, NOW, SETTINGS).compact())
          .isFalse();
    }

    @Test
    void smallTablesAreNeverCompacted() {
      var decision = CompactionPolicy.decide(new TableSize("tx_input", 900L * 1024 * 1024, 1024 * 1024), null, NOW,
          SETTINGS);

      assertThat(decision.compact()).isFalse();
      assertThat(decision.reason()).contains("minimum size");
    }

    @Test
    void aTableWithoutStatisticsIsSkipped() {
      var decision = CompactionPolicy.decide(new TableSize("t", 100 * GB, 0), null, NOW, SETTINGS);

      assertThat(decision.compact()).isFalse();
      assertThat(decision.reason()).isEqualTo("no statistics");
    }

    @Test
    void aTableCompactedLessThanTheMinimumIntervalAgoIsSkipped() {
      Instant sixDaysAgo = NOW.minus(Duration.ofDays(6));

      var decision = CompactionPolicy.decide(new TableSize("t", 100 * GB, 10 * GB), sixDaysAgo, NOW, SETTINGS);

      assertThat(decision.compact()).isFalse();
      assertThat(decision.reason()).contains("compacted at");
    }

    @Test
    void aTableCompactedLongerAgoThanTheMinimumIntervalIsCompactedAgain() {
      Instant eightDaysAgo = NOW.minus(Duration.ofDays(8));

      assertThat(CompactionPolicy.decide(new TableSize("t", 100 * GB, 10 * GB), eightDaysAgo, NOW, SETTINGS).compact())
          .isTrue();
    }
  }

  @Nested
  class Window {

    @Test
    void noWindowMeansAnyTime() {
      assertThat(SETTINGS.isInsideWindow(LocalTime.of(14, 0))).isTrue();
    }

    @Test
    void aWindowWithinOneDay() {
      CompactionSettings window = settings(LocalTime.of(2, 0), LocalTime.of(5, 0));

      assertThat(window.isInsideWindow(LocalTime.of(2, 0))).isTrue();
      assertThat(window.isInsideWindow(LocalTime.of(4, 59))).isTrue();
      assertThat(window.isInsideWindow(LocalTime.of(5, 0))).isFalse();
      assertThat(window.isInsideWindow(LocalTime.of(1, 59))).isFalse();
    }

    @Test
    void aWindowOverMidnight() {
      CompactionSettings window = settings(LocalTime.of(22, 0), LocalTime.of(4, 0));

      assertThat(window.isInsideWindow(LocalTime.of(23, 0))).isTrue();
      assertThat(window.isInsideWindow(LocalTime.of(3, 0))).isTrue();
      assertThat(window.isInsideWindow(LocalTime.of(12, 0))).isFalse();
    }

    @Test
    void parsesTheWindowAndBlankMeansNone() {
      assertThat(CompactionSettings.parseWindow("02:00-05:00")).containsExactly(LocalTime.of(2, 0), LocalTime.of(5, 0));
      assertThat(CompactionSettings.parseWindow(" ")).containsExactly(null, null);
      assertThatThrownBy(() -> CompactionSettings.parseWindow("02:00")).isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  void tableNamesMustBePlainIdentifiers() {
    assertThatThrownBy(() -> new CompactionSettings(List.of("address_utxo; DROP TABLE block"), 3, GB,
        Duration.ofDays(7), null, null, Duration.ofSeconds(5)))
        .isInstanceOf(IllegalArgumentException.class);
  }

}
