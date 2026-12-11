package org.cardanofoundation.rosetta.api.account.model.repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import lombok.RequiredArgsConstructor;

import org.jooq.DSLContext;
import org.jooq.Record;
import org.springframework.stereotype.Repository;

import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;

/**
 * Reads the Rosetta-owned balance aggregate maintained by the indexer ({@code rosetta_address_balance},
 * {@code rosetta_address_balance_delta}, {@code rosetta_address_balance_state}).
 * Run inside a REPEATABLE READ transaction, so the state and the balances come from the same snapshot.
 */
@Repository
@RequiredArgsConstructor
public class AddressBalanceAggregateRepository {

  private static final String BALANCE_AT_BLOCK_SQL = """
      SELECT coalesce(c.unit, d.unit) AS unit, coalesce(c.quantity, 0) - coalesce(d.delta, 0) AS quantity
      FROM (SELECT unit, quantity FROM rosetta_address_balance WHERE address = ?) c
      FULL JOIN (SELECT unit, sum(delta) AS delta FROM rosetta_address_balance_delta
                 WHERE address = ? AND block > ? GROUP BY unit) d ON d.unit = c.unit
      """;

  private final DSLContext dsl;

  /**
   * The balances of {@code address} at block {@code blockNumber}, or empty when the aggregate cannot answer:
   * not bootstrapped, not yet at that block, or the block is older than the delta journal.
   */
  public Optional<List<AddressBalance>> findBalanceAtBlock(String address, long blockNumber) {
    Optional<Record> state = dsl.resultQuery(
            "SELECT last_block, journal_from_block FROM rosetta_address_balance_state WHERE id = 1")
        .fetchOptional();
    if (state.isEmpty()
        || blockNumber > state.get().get(0, Long.class)
        || blockNumber < state.get().get(1, Long.class)) {
      return Optional.empty();
    }
    List<AddressBalance> balances = dsl.resultQuery(BALANCE_AT_BLOCK_SQL, address, address, blockNumber)
        .fetch()
        .stream()
        .filter(r -> r.get(1, BigDecimal.class).signum() != 0)
        .map(r -> AddressBalance.builder()
            .address(address)
            .unit(r.get(0, String.class))
            .quantity(r.get(1, BigDecimal.class).toBigIntegerExact())
            .number(blockNumber)
            .build())
        .toList();

    return Optional.of(balances);
  }

}
