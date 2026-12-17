package org.cardanofoundation.rosetta.api.account.service.aggregate;

import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressBalanceCurrentRepository;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressBalanceCurrentRepository.CurrentRow;
import org.cardanofoundation.rosetta.api.account.service.LedgerAccountService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BalanceAggregateCheckTest {

  private static final String A = "addr_test1vru64wlzn85v7fecg0mz33lh00wlggqtquvzzuhf6vusyes32jz9w";
  private static final String B = "addr_test1qz5t8wq55e09usmh07ymxry8atzwxwt2nwwzfngg6esffxvw2pfap6uqmkj3n6zmlrsgz397md2gt7yqs5p255uygaesx608y5";
  private static final String TOKEN = "b0d07d45fe9514f80213f4020e5a61241458be626841cde717cb38a76e7574636f696e";
  private static final long BLOCK = 100L;

  private static CurrentRow row(String address, String unit, long quantity, long block) {
    return new CurrentRow(address, unit, BigInteger.valueOf(quantity), block);
  }

  private static AddressBalance utxo(String address, String unit, long quantity) {
    return AddressBalance.builder().address(address).unit(unit).quantity(BigInteger.valueOf(quantity)).build();
  }

  @Nested
  class Compare {

    @Test
    void equalBalancesMatch() {
      assertThat(BalanceAggregateCheck.compare(A, BLOCK,
          List.of(row(A, "lovelace", 5, 90), row(A, TOKEN, 7, 95)),
          List.of(utxo(A, TOKEN, 7), utxo(A, "lovelace", 5)))).isEmpty();
    }

    @Test
    void zeroBalancesInTheTableAreIgnored() {
      assertThat(BalanceAggregateCheck.compare(A, BLOCK,
          List.of(row(A, "lovelace", 5, 90), row(A, TOKEN, 0, 95)), List.of(utxo(A, "lovelace", 5)))).isEmpty();
    }

    @Test
    void aDifferentQuantityIsAMismatch() {
      assertThat(BalanceAggregateCheck.compare(A, BLOCK, List.of(row(A, "lovelace", 6, 90)),
          List.of(utxo(A, "lovelace", 5)))).hasValueSatisfying(m -> {
            assertThat(m.address()).isEqualTo(A);
            assertThat(m.aggregate()).containsEntry("lovelace", BigInteger.valueOf(6));
            assertThat(m.utxos()).containsEntry("lovelace", BigInteger.valueOf(5));
          });
    }

    @Test
    void aMissingOrExtraUnitIsAMismatch() {
      assertThat(BalanceAggregateCheck.compare(A, BLOCK, List.of(row(A, "lovelace", 5, 90)),
          List.of(utxo(A, "lovelace", 5), utxo(A, TOKEN, 1)))).isPresent();
      assertThat(BalanceAggregateCheck.compare(A, BLOCK, List.of(row(A, "lovelace", 5, 90), row(A, TOKEN, 1, 90)),
          List.of(utxo(A, "lovelace", 5)))).isPresent();
    }

    @Test
    void aNegativeBalanceIsAMismatch() {
      assertThat(BalanceAggregateCheck.compare(A, BLOCK, List.of(row(A, "lovelace", -1, 90)), List.of())).isPresent();
    }

    @Test
    void rowsChangedAfterTheBlockAreDetected() {
      assertThat(BalanceAggregateCheck.changedAfter(List.of(row(A, "lovelace", 5, 100)), BLOCK)).isFalse();
      assertThat(BalanceAggregateCheck.changedAfter(List.of(row(A, "lovelace", 5, 101)), BLOCK)).isTrue();
    }
  }

  @Nested
  class Check {

    @Mock
    private AddressBalanceCurrentRepository repository;
    @Mock
    private LedgerAccountService ledgerAccountService;
    @InjectMocks
    private BalanceAggregateCheck check;

    @Test
    void reportsNothingWhileTheModuleHasNotProcessedAnyBlock() {
      when(repository.findLastProcessedBlock()).thenReturn(Optional.empty());

      BalanceAggregateCheck.Result result = check.check(10, 10);

      assertThat(result.block()).isNull();
      assertThat(result.compared()).isZero();
      verifyNoInteractions(ledgerAccountService);
    }

    @Test
    void comparesTheSampleAtTheLastProcessedBlockAndSkipsAddressesChangedAfterIt() {
      when(repository.findLastProcessedBlock()).thenReturn(Optional.of(BLOCK));
      when(repository.findSlotOfBlock(BLOCK)).thenReturn(Optional.of(10_000L));
      when(repository.findAddressesReceivingOutputs(10_000L - BalanceAggregateCheck.RECENT_SLOTS, 10_000L, 10))
          .thenReturn(List.of(A));
      when(repository.findAddressesFrom(anyString(), eq(10))).thenReturn(List.of(B));
      when(repository.findCurrentRows(List.of(A, B).stream().collect(java.util.stream.Collectors.toCollection(
          java.util.LinkedHashSet::new))))
          .thenReturn(List.of(row(A, "lovelace", 6, 90), row(B, "lovelace", 1, 101)));
      when(ledgerAccountService.sumUnspentOutputs(A, BLOCK)).thenReturn(List.of(utxo(A, "lovelace", 5)));

      BalanceAggregateCheck.Result result = check.check(10, 10);

      assertThat(result.block()).isEqualTo(BLOCK);
      assertThat(result.compared()).isEqualTo(1);
      assertThat(result.mismatches()).extracting(BalanceAggregateCheck.Mismatch::address).containsExactly(A);
      verify(ledgerAccountService, never()).sumUnspentOutputs(eq(B), anyLong());
    }

    @Test
    void startsFromTheBeginningOfTheKeyWhenTheRandomKeyIsPastTheLastAddress() {
      when(repository.findLastProcessedBlock()).thenReturn(Optional.of(BLOCK));
      when(repository.findSlotOfBlock(BLOCK)).thenReturn(Optional.empty());
      when(repository.findAddressesFrom(anyString(), anyInt())).thenReturn(List.of());
      lenient().when(repository.findAddressesFrom(eq(""), anyInt())).thenReturn(List.of(A));
      when(repository.findCurrentRows(java.util.Set.of(A))).thenReturn(List.of(row(A, "lovelace", 5, 90)));
      when(ledgerAccountService.sumUnspentOutputs(A, BLOCK)).thenReturn(List.of(utxo(A, "lovelace", 5)));

      BalanceAggregateCheck.Result result = check.check(10, 10);

      assertThat(result.compared()).isEqualTo(1);
      assertThat(result.mismatches()).isEmpty();
    }
  }

}
