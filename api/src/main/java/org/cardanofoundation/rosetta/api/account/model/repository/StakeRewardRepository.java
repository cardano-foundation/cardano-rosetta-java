package org.cardanofoundation.rosetta.api.account.model.repository;

import java.math.BigDecimal;
import java.math.BigInteger;

import lombok.RequiredArgsConstructor;

import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

/**
 * Withdrawable reward balance of a stake address at a given block, from yaci-store's adapot reward history
 * ({@code reward}, {@code reward_rest}, {@code instant_reward}) and the staking store's {@code withdrawal} table.
 *
 * <p>Same rule as yaci-store's {@code RewardStorageReaderImpl.findWithdrawableRewardByAddress} (current balance),
 * evaluated as of the block: a withdrawal always takes the whole reward balance, so the balance at block N is the sum
 * of the rewards recorded after the address's last withdrawal at or before N, recorded at or before N, and spendable
 * in N's epoch.</p>
 *
 * <p>Plain, portable SQL (PostgreSQL and H2).</p>
 */
@Repository
@RequiredArgsConstructor
public class StakeRewardRepository {

  private static final String WITHDRAWABLE_AT_BLOCK_SQL = """
      WITH b AS (SELECT slot, epoch FROM block WHERE number = ?)
      SELECT COALESCE(SUM(r.amount), 0)
      FROM (
          SELECT amount, spendable_epoch, slot FROM reward WHERE address = ?
          UNION ALL
          SELECT amount, spendable_epoch, slot FROM reward_rest WHERE address = ?
          UNION ALL
          SELECT amount, spendable_epoch, slot FROM instant_reward WHERE address = ?
      ) r, b
      WHERE r.slot <= b.slot
        AND r.spendable_epoch <= b.epoch
        AND r.slot > COALESCE((SELECT MAX(w.slot) FROM withdrawal w WHERE w.address = ? AND w.slot <= b.slot), -1)
      """;

  private final DSLContext dsl;

  /** The withdrawable rewards of {@code stakeAddress} at block {@code blockNumber}; zero if it has none. */
  public BigInteger findWithdrawableRewardsAtBlock(String stakeAddress, long blockNumber) {
    BigDecimal amount = dsl.resultQuery(WITHDRAWABLE_AT_BLOCK_SQL,
            blockNumber, stakeAddress, stakeAddress, stakeAddress, stakeAddress)
        .fetchOne(0, BigDecimal.class);

    return amount == null ? BigInteger.ZERO : amount.toBigIntegerExact();
  }

}
