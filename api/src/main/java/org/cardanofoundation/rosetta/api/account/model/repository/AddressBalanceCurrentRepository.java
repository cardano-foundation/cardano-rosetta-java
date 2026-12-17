package org.cardanofoundation.rosetta.api.account.model.repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;

import lombok.Builder;
import lombok.RequiredArgsConstructor;

import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;

/**
 * Reads yaci-store's current balance per (address, unit) ({@code address_balance_current}, account module,
 * {@code BALANCE_AGGREGATE_ENABLED}).
 *
 * <p>The table only holds the latest balance. It answers for block {@code N} when the module has processed at least up
 * to {@code N} ({@code account_config.last_account_balance_processed_block}) and none of the address's rows changed
 * after {@code N}: the address's balance is then the same at {@code N} as now. Otherwise, the caller sums the unspent
 * outputs as before. Both are read in one statement, so from one snapshot.</p>
 */
@Repository
@RequiredArgsConstructor
public class AddressBalanceCurrentRepository {

  static final String LAST_PROCESSED_BLOCK_CONFIG_ID = "last_account_balance_processed_block";

  // one row per unit, or one row with a null unit when the address has no balance rows; none if not synced yet
  private static final String CURRENT_BALANCE_SQL = """
      SELECT cfg.block AS last_processed_block, b.unit, b.quantity, b.block
      FROM account_config cfg
      LEFT JOIN address_balance_current b ON b.address = ?
      WHERE cfg.config_id = ?
      """;

  private final DSLContext dsl;

  /**
   * The balances of {@code address} at block {@code blockNumber}, or empty when the current balance table cannot tell.
   */
  public Optional<List<AddressBalance>> findBalanceAtBlock(String address, long blockNumber) {
    List<Row> rows = dsl.resultQuery(CURRENT_BALANCE_SQL, address, LAST_PROCESSED_BLOCK_CONFIG_ID)
        .fetch(r -> Row.builder()
            .lastProcessedBlock(r.get(0, Long.class))
            .unit(r.get(1, String.class))
            .quantity(r.get(2, BigDecimal.class))
            .block(r.get(3, Long.class))
            .build());

    return balancesAtBlock(address, blockNumber, rows);
  }

  static Optional<List<AddressBalance>> balancesAtBlock(String address, long blockNumber, List<Row> rows) {
    if (rows.isEmpty()) {
      return Optional.empty(); // the account module has not processed any block yet
    }
    Long lastProcessedBlock = rows.getFirst().lastProcessedBlock();
    if (lastProcessedBlock == null || lastProcessedBlock < blockNumber) {
      return Optional.empty(); // not processed up to the requested block yet
    }
    List<AddressBalance> balances = new ArrayList<>();
    for (Row row : rows) {
      if (row.unit() == null) {
        continue; // no balance rows for the address (LEFT JOIN without a match)
      }
      if (row.block() == null || row.block() > blockNumber || row.quantity() == null || row.quantity().signum() < 0) {
        return Optional.empty(); // changed after the requested block, or not a valid balance: sum the outputs
      }
      if (row.quantity().signum() > 0) { // zero balances stay in the table, the UTxO sum has no such entry
        balances.add(AddressBalance.builder()
            .address(address)
            .unit(row.unit())
            .quantity(row.quantity().toBigIntegerExact())
            .number(row.block())
            .build());
      }
    }

    return Optional.of(balances);
  }

  @Builder
  record Row(@Nullable Long lastProcessedBlock,
             @Nullable String unit,
             @Nullable BigDecimal quantity,
             @Nullable Long block) {
  }

}
