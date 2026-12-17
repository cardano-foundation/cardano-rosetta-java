package org.cardanofoundation.rosetta.api.account.model.repository;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressBalanceCurrentRepository.Row;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class AddressBalanceCurrentRepositoryTest {

  private static final String ADDRESS = "addr_test1vru64wlzn85v7fecg0mz33lh00wlggqtquvzzuhf6vusyes32jz9w";
  private static final String TOKEN = "b0d07d45fe9514f80213f4020e5a61241458be626841cde717cb38a7" + "6e7574636f696e";

  private static Row row(long lastProcessedBlock, String unit, long quantity, long block) {
    return new Row(lastProcessedBlock, unit, BigDecimal.valueOf(quantity), block);
  }

  @Nested
  class Applies {

    @Test
    void returnsTheBalancesWhenNoRowChangedAfterTheBlock() {
      var balances = AddressBalanceCurrentRepository.balancesAtBlock(ADDRESS, 100,
          List.of(row(100, "lovelace", 5_000_000, 90), row(100, TOKEN, 7, 100)));

      assertThat(balances).hasValueSatisfying(list -> assertThat(list)
          .extracting(AddressBalance::unit, AddressBalance::quantity, AddressBalance::number)
          .containsExactly(
              tuple("lovelace", BigInteger.valueOf(5_000_000), 90L),
              tuple(TOKEN, BigInteger.valueOf(7), 100L)));
    }

    @Test
    void appliesToAnOlderBlockWhenTheAddressDidNotChangeSince() {
      var balances = AddressBalanceCurrentRepository.balancesAtBlock(ADDRESS, 95,
          List.of(row(120, "lovelace", 5_000_000, 90)));

      assertThat(balances).hasValueSatisfying(list -> assertThat(list).hasSize(1));
    }

    @Test
    void leavesOutZeroBalances() {
      var balances = AddressBalanceCurrentRepository.balancesAtBlock(ADDRESS, 100,
          List.of(row(100, "lovelace", 1, 80), row(100, TOKEN, 0, 85)));

      assertThat(balances).hasValueSatisfying(list -> assertThat(list)
          .extracting(AddressBalance::unit).containsExactly("lovelace"));
    }

    @Test
    void anAddressWithoutBalanceRowsHasNoBalance() {
      var balances = AddressBalanceCurrentRepository.balancesAtBlock(ADDRESS, 100,
          List.of(new Row(100L, null, null, null)));

      assertThat(balances).hasValueSatisfying(list -> assertThat(list).isEmpty());
    }
  }

  @Nested
  class DoesNotApply {

    @Test
    void whenTheModuleHasNotProcessedAnyBlock() {
      assertThat(AddressBalanceCurrentRepository.balancesAtBlock(ADDRESS, 100, List.of())).isEmpty();
    }

    @Test
    void whenTheModuleIsBehindTheBlock() {
      assertThat(AddressBalanceCurrentRepository.balancesAtBlock(ADDRESS, 100,
          List.of(row(99, "lovelace", 5, 50)))).isEmpty();
    }

    @Test
    void whenAnyUnitChangedAfterTheBlock() {
      assertThat(AddressBalanceCurrentRepository.balancesAtBlock(ADDRESS, 100,
          List.of(row(101, "lovelace", 5, 50), row(101, TOKEN, 3, 101)))).isEmpty();
    }

    @Test
    void whenABalanceIsNegative() {
      assertThat(AddressBalanceCurrentRepository.balancesAtBlock(ADDRESS, 100,
          List.of(row(100, "lovelace", -1, 50)))).isEmpty();
    }
  }

}
