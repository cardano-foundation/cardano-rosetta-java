package org.cardanofoundation.rosetta.api.account.service;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import org.cardanofoundation.rosetta.api.account.mapper.AddressUtxoEntityToUtxo;
import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.account.model.domain.Amt;
import org.cardanofoundation.rosetta.api.account.model.entity.AddressUtxoEntity;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressBalanceCurrentRepository;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressUtxoRepository;
import org.cardanofoundation.rosetta.api.account.service.aggregate.BalanceAggregateState;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LedgerAccountServiceImplBalanceTest {

  private static final String ADDRESS = "addr_test1vru64wlzn85v7fecg0mz33lh00wlggqtquvzzuhf6vusyes32jz9w";
  private static final long BLOCK = 100L;

  @Mock
  private AddressUtxoRepository addressUtxoRepository;
  @Mock
  private AddressUtxoEntityToUtxo addressUtxoEntityToUtxo;
  @Mock
  private AddressBalanceCurrentRepository addressBalanceCurrentRepository;
  @Mock
  private BalanceAggregateState balanceAggregateState;
  @InjectMocks
  private LedgerAccountServiceImpl ledgerAccountService;

  private void unspentOutputOf(long lovelace) {
    AddressUtxoEntity utxo = mock(AddressUtxoEntity.class);
    when(utxo.getOwnerAddr()).thenReturn(ADDRESS);
    when(utxo.getBlockNumber()).thenReturn(90L);
    when(utxo.getAmounts()).thenReturn(List.of(Amt.builder().unit("lovelace").quantity(BigInteger.valueOf(lovelace)).build()));
    when(addressUtxoRepository.findUnspentUtxosByAddressAndBlock(ADDRESS, BLOCK)).thenReturn(List.of(utxo));
  }

  @Nested
  class FlagOff {

    @Test
    void sumsTheUnspentOutputsWithoutReadingTheCurrentBalance() {
      unspentOutputOf(7);

      List<AddressBalance> balances = ledgerAccountService.findBalanceByAddressAndBlock(ADDRESS, BLOCK);

      assertThat(balances).extracting(AddressBalance::quantity).containsExactly(BigInteger.valueOf(7));
      verifyNoInteractions(addressBalanceCurrentRepository);
    }
  }

  @Nested
  class FlagOn {

    @Test
    void returnsTheCurrentBalanceWhenItApplies() {
      ReflectionTestUtils.setField(ledgerAccountService, "balanceAggregateEnabled", true);
      when(balanceAggregateState.isUsable()).thenReturn(true);
      List<AddressBalance> current = List.of(AddressBalance.builder()
          .address(ADDRESS).unit("lovelace").quantity(BigInteger.TEN).number(95L).build());
      when(addressBalanceCurrentRepository.findBalanceAtBlock(ADDRESS, BLOCK)).thenReturn(Optional.of(current));

      assertThat(ledgerAccountService.findBalanceByAddressAndBlock(ADDRESS, BLOCK)).isEqualTo(current);
      verifyNoInteractions(addressUtxoRepository);
    }

    @Test
    void sumsTheUnspentOutputsWhenTheCurrentBalanceDoesNotApply() {
      ReflectionTestUtils.setField(ledgerAccountService, "balanceAggregateEnabled", true);
      when(balanceAggregateState.isUsable()).thenReturn(true);
      when(addressBalanceCurrentRepository.findBalanceAtBlock(ADDRESS, BLOCK)).thenReturn(Optional.empty());
      unspentOutputOf(7);

      List<AddressBalance> balances = ledgerAccountService.findBalanceByAddressAndBlock(ADDRESS, BLOCK);

      assertThat(balances).extracting(AddressBalance::quantity).containsExactly(BigInteger.valueOf(7));
      verify(addressUtxoRepository).findUnspentUtxosByAddressAndBlock(ADDRESS, BLOCK);
    }

    @Test
    void sumsTheUnspentOutputsWhileTheSafeguardHasNotVerifiedTheTable() {
      ReflectionTestUtils.setField(ledgerAccountService, "balanceAggregateEnabled", true);
      when(balanceAggregateState.isUsable()).thenReturn(false);
      unspentOutputOf(7);

      List<AddressBalance> balances = ledgerAccountService.findBalanceByAddressAndBlock(ADDRESS, BLOCK);

      assertThat(balances).extracting(AddressBalance::quantity).containsExactly(BigInteger.valueOf(7));
      verifyNoInteractions(addressBalanceCurrentRepository);
    }
  }

}
