package org.cardanofoundation.rosetta.api.account.service;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openapitools.client.model.AccountBalanceRequest;
import org.openapitools.client.model.AccountBalanceResponse;
import org.openapitools.client.model.AccountIdentifier;
import org.openapitools.client.model.PartialBlockIdentifier;
import org.springframework.test.util.ReflectionTestUtils;

import org.cardanofoundation.rosetta.api.account.mapper.AccountMapperImpl;
import org.cardanofoundation.rosetta.api.account.mapper.AccountMapperUtil;
import org.cardanofoundation.rosetta.api.account.mapper.AddressBalanceMapperImpl;
import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.account.model.repository.StakeRewardRepository;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockIdentifierExtended;
import org.cardanofoundation.rosetta.api.block.service.LedgerBlockService;
import org.cardanofoundation.rosetta.api.common.mapper.TokenRegistryMapperImpl;
import org.cardanofoundation.rosetta.api.common.service.TokenRegistryService;
import org.cardanofoundation.rosetta.client.YaciHttpGateway;
import org.cardanofoundation.rosetta.common.exception.ApiException;
import org.cardanofoundation.rosetta.common.mapper.DataMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * With {@code ADAPOT_ENABLED}, stake-address balances come from the adapot reward history at the requested block,
 * without a node query; with spent-UTxO pruning only within the retained window.
 */
@ExtendWith(MockitoExtension.class)
class AccountServiceImplAdapotTest {

  private static final String STAKE_ADDRESS = "stake_test1urpal63jnzqjkhn7ld5dfjzvesjs07u4pn2y88yk2a8250qgvnqhw";
  private static final String PAYMENT_ADDRESS =
      "addr_test1qz5t8wq55e09usmh07ymxry8atzwxwt2nwwzfngg6esffxvw2pfap6uqmkj3n6zmlrsgz397md2gt7yqs5p255uygaesx608y5";
  private static final long TIP = 1_000_000L;
  private static final long GRACE = 129_600L;
  private static final int STAKE_HISTORICAL_BALANCE_NOT_SUPPORTED = 5068;

  @Mock private LedgerAccountService ledgerAccountService;
  @Mock private LedgerBlockService ledgerBlockService;
  @Mock private YaciHttpGateway yaciHttpGateway;
  @Mock private TokenRegistryService tokenRegistryService;
  @Mock private StakeRewardRepository stakeRewardRepository;

  private AccountServiceImpl accountService;

  @BeforeEach
  void setUp() {
    lenient().when(tokenRegistryService.fetchMetadataForAddressBalances(any())).thenReturn(Collections.emptyMap());
    accountService = new AccountServiceImpl(ledgerAccountService, ledgerBlockService,
        new AccountMapperImpl(new AccountMapperUtil(new DataMapper(new TokenRegistryMapperImpl()))), yaciHttpGateway,
        new AddressBalanceMapperImpl(), tokenRegistryService, stakeRewardRepository);
    ReflectionTestUtils.setField(accountService, "adapotEnabled", true);
    ReflectionTestUtils.setField(accountService, "removeSpentUtxos", true);
    ReflectionTestUtils.setField(accountService, "removeSpentUtxosGraceBlocks", GRACE);
  }

  @Nested
  @DisplayName("adapot enabled, stake address")
  class Enabled {

    @Test
    void theTipIsAnsweredFromTheRewardHistoryWithoutANodeQuery() {
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(block(TIP));
      when(stakeRewardRepository.findWithdrawableRewardsAtBlock(STAKE_ADDRESS, TIP)).thenReturn(BigInteger.valueOf(5_000_000));

      AccountBalanceResponse response = accountService.getAccountBalance(request(STAKE_ADDRESS, null));

      assertThat(response.getBlockIdentifier().getIndex()).isEqualTo(TIP);
      assertThat(response.getBalances()).singleElement().satisfies(amount -> {
        assertThat(amount.getValue()).isEqualTo("5000000");
        assertThat(amount.getCurrency().getSymbol()).isEqualTo("ADA");
      });
      verifyNoInteractions(yaciHttpGateway);
    }

    @Test
    void aPastBlockInsideTheWindowIsAnsweredAtThatBlock() {
      long past = TIP - 1_000;
      when(ledgerBlockService.findBlockIdentifier(past, null)).thenReturn(Optional.of(block(past)));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(block(TIP));
      when(stakeRewardRepository.findWithdrawableRewardsAtBlock(STAKE_ADDRESS, past)).thenReturn(BigInteger.valueOf(42));

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(past)));

      assertThat(response.getBlockIdentifier().getIndex()).isEqualTo(past);
      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("42");
      verifyNoInteractions(yaciHttpGateway);
    }

    @Test
    void theOldestBlockOfTheWindowIsStillAnswered() {
      long oldest = TIP - GRACE;
      when(ledgerBlockService.findBlockIdentifier(oldest, null)).thenReturn(Optional.of(block(oldest)));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(block(TIP));
      when(stakeRewardRepository.findWithdrawableRewardsAtBlock(STAKE_ADDRESS, oldest)).thenReturn(BigInteger.ONE);

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(oldest)));

      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("1");
    }

    @Test
    void aBlockOlderThanTheWindowIsRejectedBecauseWithdrawnRewardsArePruned() {
      long tooOld = TIP - GRACE - 1;
      when(ledgerBlockService.findBlockIdentifier(tooOld, null)).thenReturn(Optional.of(block(tooOld)));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(block(TIP));

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(tooOld))))
          .isInstanceOfSatisfying(ApiException.class,
              e -> assertThat(e.getError().getCode()).isEqualTo(STAKE_HISTORICAL_BALANCE_NOT_SUPPORTED));

      verify(stakeRewardRepository, never()).findWithdrawableRewardsAtBlock(any(), any(Long.class));
      verifyNoInteractions(yaciHttpGateway);
    }

    @Test
    void withoutPruningAnyBlockIsAnswered() {
      ReflectionTestUtils.setField(accountService, "removeSpentUtxos", false);
      long oldBlock = 500_000L;
      when(ledgerBlockService.findBlockIdentifier(oldBlock, null)).thenReturn(Optional.of(block(oldBlock)));
      when(stakeRewardRepository.findWithdrawableRewardsAtBlock(STAKE_ADDRESS, oldBlock)).thenReturn(BigInteger.TEN);

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(oldBlock)));

      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("10");
      verify(ledgerBlockService, never()).findLatestBlockIdentifier();
    }

    @Test
    void anUnknownBlockIsStillBlockNotFound() {
      when(ledgerBlockService.findBlockIdentifier(77L, null)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(77L))))
          .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getError().getCode()).isEqualTo(4001));

      verifyNoInteractions(stakeRewardRepository, yaciHttpGateway);
    }
  }

  @Nested
  @DisplayName("adapot enabled, payment address (unchanged)")
  class PaymentAddress {

    @Test
    void isServedFromTheUtxos() {
      long past = TIP - 10;
      when(ledgerBlockService.findBlockIdentifier(past, null)).thenReturn(Optional.of(block(past)));
      when(ledgerAccountService.findBalanceByAddressAndBlock(PAYMENT_ADDRESS, past)).thenReturn(List.of(
          AddressBalance.builder().address(PAYMENT_ADDRESS).unit("lovelace").number(past).quantity(BigInteger.TWO).build()));

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(PAYMENT_ADDRESS, new PartialBlockIdentifier().index(past)));

      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("2");
      verifyNoInteractions(stakeRewardRepository, yaciHttpGateway);
    }
  }

  @Nested
  @DisplayName("adapot disabled (behaviour of #954)")
  class Disabled {

    @Test
    void aPastBlockIsRejectedAndTheRewardHistoryIsNotRead() {
      ReflectionTestUtils.setField(accountService, "adapotEnabled", false);
      long past = TIP - 1;
      when(ledgerBlockService.findBlockIdentifier(past, null)).thenReturn(Optional.of(block(past)));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(block(TIP));

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(past))))
          .isInstanceOfSatisfying(ApiException.class,
              e -> assertThat(e.getError().getCode()).isEqualTo(STAKE_HISTORICAL_BALANCE_NOT_SUPPORTED));

      verifyNoInteractions(stakeRewardRepository, yaciHttpGateway);
    }
  }

  private static AccountBalanceRequest request(String address, PartialBlockIdentifier blockIdentifier) {
    return AccountBalanceRequest.builder()
        .accountIdentifier(AccountIdentifier.builder().address(address).build())
        .blockIdentifier(blockIdentifier)
        .build();
  }

  private static BlockIdentifierExtended block(long number) {
    return BlockIdentifierExtended.builder().number(number).hash("hash-" + number).slot(number * 20)
        .blockTimeInSeconds(number).build();
  }

}
