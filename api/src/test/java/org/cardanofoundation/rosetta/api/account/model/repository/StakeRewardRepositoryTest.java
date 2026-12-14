package org.cardanofoundation.rosetta.api.account.model.repository;

import java.math.BigInteger;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the withdrawable-reward query against an in-memory H2 database with the columns it reads from yaci-store's
 * {@code block}, {@code reward}, {@code reward_rest}, {@code instant_reward} and {@code withdrawal} tables.
 *
 * <p>Chain used by the tests: one block per epoch boundary, epoch e starts at slot e * 1000.</p>
 */
class StakeRewardRepositoryTest {

  private static final String ADDRESS = "stake1uxyz";
  private static final String OTHER = "stake1uother";

  private Connection connection;
  private DSLContext dsl;
  private StakeRewardRepository repository;

  @BeforeEach
  void setUp() throws SQLException {
    connection = DriverManager.getConnection("jdbc:h2:mem:rewards-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
    dsl = DSL.using(connection, SQLDialect.H2);
    dsl.execute("CREATE TABLE block (number BIGINT PRIMARY KEY, slot BIGINT, epoch INT)");
    for (String table : new String[] {"reward", "reward_rest", "instant_reward"}) {
      dsl.execute("CREATE TABLE " + table + " (address VARCHAR(255), amount NUMERIC(38), spendable_epoch INT, slot BIGINT)");
    }
    dsl.execute("CREATE TABLE withdrawal (address VARCHAR(255), amount NUMERIC(38), slot BIGINT)");
    // blocks: number n at slot n * 100, epoch = slot / 1000
    for (long n = 1; n <= 60; n++) {
      dsl.execute("INSERT INTO block VALUES (?, ?, ?)", n, n * 100, (int) (n * 100 / 1000));
    }
    repository = new StakeRewardRepository(dsl);
  }

  @AfterEach
  void tearDown() throws SQLException {
    connection.close();
  }

  @Nested
  @DisplayName("rewards")
  class Rewards {

    @Test
    void noRewardsIsZero() {
      assertThat(atBlock(50)).isZero();
    }

    @Test
    void spendableRewardsAreSummed() {
      reward("reward", ADDRESS, 1_000, 2, 2_000);  // recorded at the start of epoch 2, spendable in epoch 2
      reward("reward", ADDRESS, 500, 3, 3_000);

      assertThat(atBlock(35)).isEqualTo(1_500);   // block 35: slot 3500, epoch 3
    }

    @Test
    void rewardsNotYetSpendableInTheBlocksEpochAreExcluded() {
      reward("reward", ADDRESS, 1_000, 2, 2_000);
      reward("reward", ADDRESS, 700, 5, 3_000);   // already recorded, spendable only from epoch 5

      assertThat(atBlock(35)).isEqualTo(1_000);
      assertThat(atBlock(55)).isEqualTo(1_700);
    }

    @Test
    void rewardsRecordedAfterTheBlockAreExcluded() {
      reward("reward", ADDRESS, 1_000, 2, 2_000);
      reward("reward", ADDRESS, 400, 3, 3_200);   // recorded at slot 3200

      assertThat(atBlock(31)).isEqualTo(1_000);   // slot 3100
      assertThat(atBlock(32)).isEqualTo(1_400);   // slot 3200
    }

    @Test
    void refundsAndInstantRewardsCount() {
      reward("reward", ADDRESS, 1_000, 2, 2_000);
      reward("reward_rest", ADDRESS, 2_000_000, 3, 3_000);  // e.g. a deposit refund
      reward("instant_reward", ADDRESS, 300, 3, 3_000);     // MIR

      assertThat(atBlock(35)).isEqualTo(2_001_300);
    }

    @Test
    void otherAddressesAreIgnored() {
      reward("reward", ADDRESS, 1_000, 2, 2_000);
      reward("reward", OTHER, 9_999, 2, 2_000);
      withdrawal(OTHER, 9_999, 2_500);

      assertThat(atBlock(30)).isEqualTo(1_000);
    }
  }

  @Nested
  @DisplayName("withdrawals")
  class Withdrawals {

    @Test
    void aWithdrawalResetsTheBalance() {
      reward("reward", ADDRESS, 1_000, 2, 2_000);
      reward("reward", ADDRESS, 500, 3, 3_000);
      withdrawal(ADDRESS, 1_500, 3_500);         // withdraws everything spendable at slot 3500

      assertThat(atBlock(36)).isZero();           // slot 3600, after the withdrawal
    }

    @Test
    void theBalanceBeforeAWithdrawalStillCountsItsRewards() {
      reward("reward", ADDRESS, 1_000, 2, 2_000);
      reward("reward", ADDRESS, 500, 3, 3_000);
      withdrawal(ADDRESS, 1_500, 3_500);

      assertThat(atBlock(34)).isEqualTo(1_500);   // slot 3400, before the withdrawal
    }

    @Test
    void rewardsAfterTheWithdrawalAccumulateAgain() {
      reward("reward", ADDRESS, 1_000, 2, 2_000);
      withdrawal(ADDRESS, 1_000, 2_500);
      reward("reward", ADDRESS, 800, 4, 4_000);
      reward("reward_rest", ADDRESS, 200, 4, 4_000);

      assertThat(atBlock(45)).isEqualTo(1_000);   // epoch 4: 800 + 200, the 1,000 was withdrawn
    }

    @Test
    void onlyTheLastWithdrawalAtOrBeforeTheBlockMatters() {
      reward("reward", ADDRESS, 100, 2, 2_000);
      withdrawal(ADDRESS, 100, 2_500);
      reward("reward", ADDRESS, 200, 3, 3_000);
      withdrawal(ADDRESS, 200, 3_500);
      reward("reward", ADDRESS, 300, 4, 4_000);

      assertThat(atBlock(31)).isEqualTo(200);
      assertThat(atBlock(41)).isEqualTo(300);
    }

    @Test
    void aWithdrawalAfterTheBlockDoesNotChangeTheBalanceAtTheBlock() {
      reward("reward", ADDRESS, 1_000, 2, 2_000);
      withdrawal(ADDRESS, 1_000, 5_000);

      assertThat(atBlock(40)).isEqualTo(1_000);
    }
  }

  @Test
  void anUnknownBlockGivesZero() {
    reward("reward", ADDRESS, 1_000, 0, 0);

    assertThat(repository.findWithdrawableRewardsAtBlock(ADDRESS, 9_999)).isZero();
  }

  private long atBlock(long blockNumber) {
    BigInteger amount = repository.findWithdrawableRewardsAtBlock(ADDRESS, blockNumber);
    return amount.longValueExact();
  }

  private void reward(String table, String address, long amount, int spendableEpoch, long slot) {
    dsl.execute("INSERT INTO " + table + " (address, amount, spendable_epoch, slot) VALUES (?, ?, ?, ?)",
        address, amount, spendableEpoch, slot);
  }

  private void withdrawal(String address, long amount, long slot) {
    dsl.execute("INSERT INTO withdrawal (address, amount, slot) VALUES (?, ?, ?)", address, amount, slot);
  }

}
