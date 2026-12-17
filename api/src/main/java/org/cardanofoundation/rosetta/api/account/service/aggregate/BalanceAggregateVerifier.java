package org.cardanofoundation.rosetta.api.account.service.aggregate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

import lombok.extern.slf4j.Slf4j;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import org.cardanofoundation.rosetta.api.account.service.aggregate.BalanceAggregateState.Status;

/**
 * Safeguard for {@code BALANCE_AGGREGATE_ENABLED} (runs only when it is on). Operators run Rosetta without us watching
 * their logs, so it acts on its own: until a check against the unspent outputs comes out clean, and for good after any
 * mismatch (until a restart), {@code /account/balance} sums the unspent outputs instead of reading
 * {@code address_balance_current}. Balances stay correct either way; only the speed-up is lost.
 *
 * <p>Checks every {@code BALANCE_AGGREGATE_CHECK_INTERVAL_SECONDS} once verified, every minute until then. The state
 * is visible in {@code /actuator/health} (component {@code balanceAggregate}, always UP: the API keeps serving correct
 * balances) and in the metrics {@code rosetta.balance.aggregate.state} (1 verified, 0 not verified, -1 disabled) and
 * {@code rosetta.balance.aggregate.mismatches}.</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "cardano.rosetta.BALANCE_AGGREGATE_ENABLED", havingValue = "true")
public class BalanceAggregateVerifier {

  private final BalanceAggregateCheck check;
  private final BalanceAggregateState state;
  private final Clock clock;
  private final Duration interval;
  private final int recentAddresses;
  private final int randomAddresses;
  private final Counter mismatchCounter;

  public BalanceAggregateVerifier(BalanceAggregateCheck check, BalanceAggregateState state, MeterRegistry meterRegistry,
                                  @Value("${cardano.rosetta.BALANCE_AGGREGATE_CHECK_INTERVAL_SECONDS:3600}") long intervalSeconds,
                                  @Value("${cardano.rosetta.BALANCE_AGGREGATE_CHECK_RECENT_ADDRESSES:50}") int recentAddresses,
                                  @Value("${cardano.rosetta.BALANCE_AGGREGATE_CHECK_RANDOM_ADDRESSES:50}") int randomAddresses) {
    this(check, state, meterRegistry, Clock.systemUTC(), Duration.ofSeconds(intervalSeconds), recentAddresses,
        randomAddresses);
  }

  BalanceAggregateVerifier(BalanceAggregateCheck check, BalanceAggregateState state, MeterRegistry meterRegistry,
                           Clock clock, Duration interval, int recentAddresses, int randomAddresses) {
    this.check = check;
    this.state = state;
    this.clock = clock;
    this.interval = interval;
    this.recentAddresses = recentAddresses;
    this.randomAddresses = randomAddresses;
    this.mismatchCounter = Counter.builder("rosetta.balance.aggregate.mismatches")
        .description("Addresses whose address_balance_current differed from their unspent outputs")
        .register(meterRegistry);
    Gauge.builder("rosetta.balance.aggregate.state", state, s -> switch (s.snapshot().status()) {
          case VERIFIED -> 1;
          case NOT_VERIFIED -> 0;
          case DISABLED -> -1;
        })
        .description("Balance aggregate safeguard: 1 verified (in use), 0 not verified yet, -1 disabled by a mismatch")
        .register(meterRegistry);
  }

  @Scheduled(initialDelay = 60, fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
  public void verifyIfDue() {
    BalanceAggregateState.Snapshot current = state.snapshot();
    if (current.status() == Status.DISABLED) {
      return;
    }
    Instant now = clock.instant();
    if (current.status() == Status.VERIFIED && current.lastCheck() != null
        && current.lastCheck().plus(interval).isAfter(now)) {
      return;
    }
    verify(now);
  }

  void verify(Instant now) {
    BalanceAggregateCheck.Result result;
    try {
      result = check.check(recentAddresses, randomAddresses);
    } catch (RuntimeException e) {
      log.warn("Balance aggregate check failed, will retry: {}", e.getMessage());
      state.markInconclusive(now, "check failed: " + e.getMessage());
      return;
    }
    if (!result.mismatches().isEmpty()) {
      mismatchCounter.increment(result.mismatches().size());
      result.mismatches().forEach(m -> log.error(
          "BALANCE_AGGREGATE_ENABLED: at block {}, address {} has {} in address_balance_current but {} in its unspent "
              + "outputs.", m.block(), m.address(), m.aggregate(), m.utxos()));
      log.error("BALANCE_AGGREGATE_ENABLED: {} of {} checked addresses differ. /account/balance stops reading "
              + "address_balance_current and sums unspent outputs until Rosetta is restarted: balances stay correct, "
              + "only slower. Please report this (the lines above, the block, the Rosetta and yaci-store versions) at "
              + "https://github.com/cardano-foundation/cardano-rosetta-java/issues",
          result.mismatches().size(), result.compared());
      state.disable(now, "%d of %d checked addresses differ at block %d (first: %s)".formatted(
          result.mismatches().size(), result.compared(), result.block(), result.mismatches().getFirst().address()));
      return;
    }
    if (result.compared() == 0) {
      state.markInconclusive(now, result.block() == null
          ? "the account module has not processed any block yet" : "no address could be compared at block " + result.block());
      return;
    }
    if (state.snapshot().status() == Status.NOT_VERIFIED) {
      log.info("BALANCE_AGGREGATE_ENABLED: {} addresses match their unspent outputs at block {}; "
          + "/account/balance now reads address_balance_current", result.compared(), result.block());
    }
    state.markVerified(now);
  }

}
