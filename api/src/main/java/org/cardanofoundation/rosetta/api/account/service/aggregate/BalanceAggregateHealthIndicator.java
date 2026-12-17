package org.cardanofoundation.rosetta.api.account.service.aggregate;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * {@code /actuator/health} component {@code balanceAggregate} (only with {@code BALANCE_AGGREGATE_ENABLED}). Always UP:
 * when the aggregate is not used, balances are still served correctly from the unspent outputs. Not part of the
 * readiness group.
 */
@Component("balanceAggregate")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "cardano.rosetta.BALANCE_AGGREGATE_ENABLED", havingValue = "true")
public class BalanceAggregateHealthIndicator implements HealthIndicator {

  private final BalanceAggregateState state;

  @Override
  public Health health() {
    BalanceAggregateState.Snapshot snapshot = state.snapshot();
    Health.Builder health = Health.up()
        .withDetail("status", snapshot.status().name())
        .withDetail("inUse", snapshot.status() == BalanceAggregateState.Status.VERIFIED);
    if (snapshot.lastCheck() != null) {
      health.withDetail("lastCheck", snapshot.lastCheck().toString());
    }
    if (snapshot.reason() != null) {
      health.withDetail("reason", snapshot.reason());
    }
    return health.build();
  }

}
