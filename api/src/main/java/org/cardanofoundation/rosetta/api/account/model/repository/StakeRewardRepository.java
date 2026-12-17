package org.cardanofoundation.rosetta.api.account.model.repository;

import java.math.BigDecimal;
import java.math.BigInteger;
import javax.annotation.Nullable;

import lombok.RequiredArgsConstructor;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record3;
import org.jooq.Table;
import org.springframework.stereotype.Repository;

import static org.cardanofoundation.rosetta.api.jooq.Tables.ADAPOT_JOBS;
import static org.cardanofoundation.rosetta.api.jooq.Tables.BLOCK;
import static org.cardanofoundation.rosetta.api.jooq.Tables.INSTANT_REWARD;
import static org.cardanofoundation.rosetta.api.jooq.Tables.REWARD;
import static org.cardanofoundation.rosetta.api.jooq.Tables.REWARD_REST;
import static org.cardanofoundation.rosetta.api.jooq.Tables.WITHDRAWAL;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.exists;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.max;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.sum;

/**
 * The withdrawable reward balance of a stake address from yaci-store's ledger state (adapot module): every reward
 * credited since the address's last withdrawal (a withdrawal always takes the whole reward balance) that is spendable
 * in the block's epoch, from {@code reward} (pool member and leader rewards, pool deposit refunds), {@code reward_rest}
 * (treasury withdrawals, proposal deposit refunds) and {@code instant_reward} (MIR). Same rule as yaci-store's
 * {@code RewardStorageReaderImpl.findWithdrawableRewardByAddress}.
 */
@Repository
@RequiredArgsConstructor
public class StakeRewardRepository {

  static final String REWARD_CALC_JOB = "REWARD_CALC";
  static final String COMPLETED = "COMPLETED";

  private final DSLContext dsl;

  /**
   * @param epoch  the epoch of the block
   * @param ready  whether the reward calculation of that epoch has completed (it runs at the epoch transition): until
   *               then the balance misses that epoch's rewards
   * @param amount the withdrawable reward balance
   */
  public record WithdrawableReward(@Nullable Integer epoch, boolean ready, BigInteger amount) {
  }

  /**
   * The withdrawable reward balance of {@code stakeAddress} at block {@code blockNumber}, read in one statement.
   */
  public WithdrawableReward findWithdrawableReward(String stakeAddress, long blockNumber) {
    Field<Integer> epoch = field(select(BLOCK.EPOCH).from(BLOCK).where(BLOCK.NUMBER.eq(blockNumber)));
    Field<Long> afterSlot = coalesce(
        field(select(max(WITHDRAWAL.SLOT)).from(WITHDRAWAL).where(WITHDRAWAL.ADDRESS.eq(stakeAddress))), inline(-1L));

    Table<?> rewards = select(REWARD.AMOUNT.as("amount")).from(REWARD)
        .where(REWARD.ADDRESS.eq(stakeAddress), REWARD.SPENDABLE_EPOCH.le(epoch), REWARD.SLOT.gt(afterSlot))
        .unionAll(select(REWARD_REST.AMOUNT.as("amount")).from(REWARD_REST)
            .where(REWARD_REST.ADDRESS.eq(stakeAddress), REWARD_REST.SPENDABLE_EPOCH.le(epoch),
                REWARD_REST.SLOT.gt(afterSlot)))
        .unionAll(select(INSTANT_REWARD.AMOUNT.as("amount")).from(INSTANT_REWARD)
            .where(INSTANT_REWARD.ADDRESS.eq(stakeAddress), INSTANT_REWARD.SPENDABLE_EPOCH.le(epoch),
                INSTANT_REWARD.SLOT.gt(afterSlot)))
        .asTable("rewards");

    Field<Boolean> ready = field(exists(selectOne().from(ADAPOT_JOBS)
        .where(ADAPOT_JOBS.EPOCH.eq(epoch), ADAPOT_JOBS.TYPE.eq(REWARD_CALC_JOB), ADAPOT_JOBS.STATUS.eq(COMPLETED))));
    Field<BigDecimal> amount = coalesce(sum(rewards.field("amount", BigInteger.class)), inline(BigDecimal.ZERO));

    Record3<Integer, Boolean, BigDecimal> result = dsl.select(epoch, ready, amount).from(rewards).fetchSingle();

    return new WithdrawableReward(result.value1(), Boolean.TRUE.equals(result.value2()),
        result.value3().toBigIntegerExact());
  }

}
