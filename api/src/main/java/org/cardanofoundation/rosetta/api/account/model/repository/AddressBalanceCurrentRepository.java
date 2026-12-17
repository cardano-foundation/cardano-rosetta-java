package org.cardanofoundation.rosetta.api.account.model.repository;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;

import lombok.RequiredArgsConstructor;

import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;

import static org.cardanofoundation.rosetta.api.jooq.Tables.ACCOUNT_CONFIG;
import static org.cardanofoundation.rosetta.api.jooq.Tables.ADDRESS_BALANCE_CURRENT;
import static org.cardanofoundation.rosetta.api.jooq.Tables.ADDRESS_UTXO;
import static org.cardanofoundation.rosetta.api.jooq.Tables.BLOCK;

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

  private final DSLContext dsl;

  /**
   * The balances of {@code address} at block {@code blockNumber}, or empty when the current balance table cannot tell.
   */
  public Optional<List<AddressBalance>> findBalanceAtBlock(String address, long blockNumber) {
    // one row per unit, or one row with a null unit when the address has no balance rows; none if not synced yet
    List<Row> rows = dsl.select(ACCOUNT_CONFIG.BLOCK, ADDRESS_BALANCE_CURRENT.UNIT, ADDRESS_BALANCE_CURRENT.QUANTITY,
            ADDRESS_BALANCE_CURRENT.BLOCK)
        .from(ACCOUNT_CONFIG)
        .leftJoin(ADDRESS_BALANCE_CURRENT).on(ADDRESS_BALANCE_CURRENT.ADDRESS.eq(address))
        .where(ACCOUNT_CONFIG.CONFIG_ID.eq(LAST_PROCESSED_BLOCK_CONFIG_ID))
        .fetch(r -> new Row(r.value1(), r.value2(), r.value3(), r.value4()));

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
            .quantity(row.quantity())
            .number(row.block())
            .build());
      }
    }

    return Optional.of(balances);
  }

  // --- reads for the safeguard (BalanceAggregateCheck) ---

  /** The last block the account module has processed, if any. */
  public Optional<Long> findLastProcessedBlock() {
    return dsl.select(ACCOUNT_CONFIG.BLOCK).from(ACCOUNT_CONFIG)
        .where(ACCOUNT_CONFIG.CONFIG_ID.eq(LAST_PROCESSED_BLOCK_CONFIG_ID))
        .fetchOptional(ACCOUNT_CONFIG.BLOCK);
  }

  public Optional<Long> findSlotOfBlock(long blockNumber) {
    return dsl.select(BLOCK.SLOT).from(BLOCK).where(BLOCK.NUMBER.eq(blockNumber)).fetchOptional(BLOCK.SLOT);
  }

  /** Addresses that received outputs in the slot range {@code [fromSlot, toSlot]} ({@code idx_address_utxo_slot}). */
  public List<String> findAddressesReceivingOutputs(long fromSlot, long toSlot, int limit) {
    return dsl.selectDistinct(ADDRESS_UTXO.OWNER_ADDR).from(ADDRESS_UTXO)
        .where(ADDRESS_UTXO.SLOT.between(fromSlot, toSlot), ADDRESS_UTXO.OWNER_ADDR.isNotNull())
        .limit(limit)
        .fetch(ADDRESS_UTXO.OWNER_ADDR);
  }

  /** Addresses of {@code address_balance_current} from {@code startKey} on, in key order (primary-key range scan). */
  public List<String> findAddressesFrom(String startKey, int limit) {
    return dsl.selectDistinct(ADDRESS_BALANCE_CURRENT.ADDRESS).from(ADDRESS_BALANCE_CURRENT)
        .where(ADDRESS_BALANCE_CURRENT.ADDRESS.ge(startKey))
        .orderBy(ADDRESS_BALANCE_CURRENT.ADDRESS)
        .limit(limit)
        .fetch(ADDRESS_BALANCE_CURRENT.ADDRESS);
  }

  /** The current balance rows of {@code addresses}. */
  public List<CurrentRow> findCurrentRows(Collection<String> addresses) {
    return dsl.select(ADDRESS_BALANCE_CURRENT.ADDRESS, ADDRESS_BALANCE_CURRENT.UNIT, ADDRESS_BALANCE_CURRENT.QUANTITY,
            ADDRESS_BALANCE_CURRENT.BLOCK)
        .from(ADDRESS_BALANCE_CURRENT)
        .where(ADDRESS_BALANCE_CURRENT.ADDRESS.in(addresses))
        .fetch(r -> new CurrentRow(r.value1(), r.value2(), r.value3(), r.value4()));
  }

  public record CurrentRow(String address, String unit, @Nullable BigInteger quantity, @Nullable Long block) {
  }

  record Row(@Nullable Long lastProcessedBlock,
             @Nullable String unit,
             @Nullable BigInteger quantity,
             @Nullable Long block) {
  }

}
