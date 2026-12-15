package org.cardanofoundation.rosetta.yaciindexer.compaction;

import java.time.Duration;
import java.time.LocalTime;
import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@Profile("!h2 & !h2-testdata & !test-integration")
@ConditionalOnProperty(value = "rosetta.compaction.enabled", havingValue = "true")
public class CompactionConfiguration {

  @Bean
  CompactionSettings compactionSettings(@Value("${rosetta.compaction.tables:address_utxo,tx_input}") String tables,
                                        @Value("${rosetta.compaction.bloat-threshold:3}") double bloatThreshold,
                                        @Value("${rosetta.compaction.min-table-size-mb:1024}") long minTableSizeMb,
                                        @Value("${rosetta.compaction.min-interval-days:7}") long minIntervalDays,
                                        @Value("${rosetta.compaction.window:}") String window,
                                        @Value("${rosetta.compaction.lock-timeout-seconds:5}") long lockTimeoutSeconds) {
    LocalTime[] parsedWindow = CompactionSettings.parseWindow(window);
    return new CompactionSettings(
        Arrays.stream(tables.split(",")).map(String::trim).filter(table -> !table.isEmpty()).toList(),
        bloatThreshold,
        minTableSizeMb * 1024 * 1024,
        Duration.ofDays(minIntervalDays),
        parsedWindow[0],
        parsedWindow[1],
        Duration.ofSeconds(lockTimeoutSeconds));
  }

}
