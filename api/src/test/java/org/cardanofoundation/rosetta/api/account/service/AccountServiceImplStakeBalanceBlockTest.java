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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openapitools.client.model.AccountBalanceRequest;
import org.openapitools.client.model.AccountBalanceResponse;
import org.openapitools.client.model.AccountIdentifier;
import org.openapitools.client.model.PartialBlockIdentifier;

import org.cardanofoundation.rosetta.api.account.mapper.AccountMapperImpl;
import org.cardanofoundation.rosetta.api.account.mapper.AccountMapperUtil;
import org.cardanofoundation.rosetta.api.account.mapper.AddressBalanceMapperImpl;
import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockIdentifierExtended;
import org.cardanofoundation.rosetta.api.block.service.LedgerBlockService;
import org.cardanofoundation.rosetta.api.common.mapper.TokenRegistryMapperImpl;
import org.cardanofoundation.rosetta.api.common.service.TokenRegistryService;
import org.cardanofoundation.rosetta.api.account.model.repository.StakeRewardRepository.WithdrawableReward;
import org.cardanofoundation.rosetta.common.exception.ApiException;
import org.cardanofoundation.rosetta.common.exception.Details;
import org.cardanofoundation.rosetta.common.mapper.DataMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * A stake address's balance is its current withdrawable rewards (the node's current ledger state), so
 * {@code /account/balance} may only answer it for the tip; a past block, including a tip that has moved on, must be
 * rejected as expired (issue #953).
 */
@ExtendWith(MockitoExtension.class)
class AccountServiceImplStakeBalanceBlockTest {

  private static final String STAKE_ADDRESS = "stake_test1urpal63jnzqjkhn7ld5dfjzvesjs07u4pn2y88yk2a8250qgvnqhw";
  private static final String PAYMENT_ADDRESS =
      "addr_test1qz5t8wq55e09usmh07ymxry8atzwxwt2nwwzfngg6esffxvw2pfap6uqmkj3n6zmlrsgz397md2gt7yqs5p255uygaesx608y5";

  private static final long TIP = 100L;
  private static final String TIP_HASH = "tiphash";
  private static final long PAST = 90L;
  private static final String PAST_HASH = "pasthash";

  private static final int STAKE_HISTORICAL_BALANCE_NOT_SUPPORTED = 5068;
  private static final int BLOCK_NOT_FOUND = 4001;
  private static final int STAKE_REWARDS_NOT_CALCULATED_YET = 5069;

  @Mock private LedgerAccountService ledgerAccountService;
  @Mock private LedgerBlockService ledgerBlockService;
  @Mock private TokenRegistryService tokenRegistryService;

  private AccountServiceImpl accountService;

  private final BlockIdentifierExtended tipBlock = block(TIP, TIP_HASH);
  private final BlockIdentifierExtended pastBlock = block(PAST, PAST_HASH);

  @BeforeEach
  void setUp() {
    lenient().when(tokenRegistryService.fetchMetadataForAddressBalances(any())).thenReturn(Collections.emptyMap());
    DataMapper dataMapper = new DataMapper(new TokenRegistryMapperImpl());
    accountService = new AccountServiceImpl(ledgerAccountService, ledgerBlockService,
        new AccountMapperImpl(new AccountMapperUtil(dataMapper)), new AddressBalanceMapperImpl(),
        tokenRegistryService);
  }

  @Nested
  @DisplayName("stake address, reward calculation of the epoch not finished")
  class RewardsNotCalculatedYet {

    @Test
    void isRejectedAsRetriable() {
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      when(ledgerAccountService.findWithdrawableReward(STAKE_ADDRESS, TIP))
          .thenReturn(new WithdrawableReward(500, false, BigInteger.TEN));

      assertThatThrownBy(() -> accountService.getAccountBalance(request(STAKE_ADDRESS, null)))
          .isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getError().getCode()).isEqualTo(STAKE_REWARDS_NOT_CALCULATED_YET);
            assertThat(e.getError().isRetriable()).isTrue();
          });
    }
  }

  @Nested
  @DisplayName("stake address, no block identifier")
  class WithoutBlockIdentifier {

    @Test
    void returnsTheCurrentRewardsAtTheTip() {
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenRewards(1_500_000L);

      AccountBalanceResponse response = accountService.getAccountBalance(request(STAKE_ADDRESS, null));

      assertThat(response.getBlockIdentifier().getIndex()).isEqualTo(TIP);
      assertThat(response.getBlockIdentifier().getHash()).isEqualTo(TIP_HASH);
      assertThat(response.getBalances()).singleElement()
          .satisfies(amount -> {
            assertThat(amount.getValue()).isEqualTo("1500000");
            assertThat(amount.getCurrency().getSymbol()).isEqualTo("ADA");
          });
    }

    @Test
    void looksUpTheTipOnlyOnce() {
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenRewards(1L);

      accountService.getAccountBalance(request(STAKE_ADDRESS, null));

      verify(ledgerBlockService, times(1)).findLatestBlockIdentifier();
      verify(ledgerBlockService, never()).findBlockIdentifier(any(), any());
    }

    @Test
    void anEmptyBlockIdentifierCountsAsNone() {
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenRewards(7L);

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier()));

      assertThat(response.getBlockIdentifier().getIndex()).isEqualTo(TIP);
      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("7");
    }
  }

  @Nested
  @DisplayName("stake address, block identifier of the tip")
  class AtTheTip {

    @Test
    void byIndex() {
      when(ledgerBlockService.findBlockIdentifier(TIP, null)).thenReturn(Optional.of(tipBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenRewards(2_000_000L);

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(TIP)));

      assertThat(response.getBlockIdentifier().getIndex()).isEqualTo(TIP);
      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("2000000");
    }

    @Test
    void byHash() {
      when(ledgerBlockService.findBlockIdentifier(null, TIP_HASH)).thenReturn(Optional.of(tipBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenRewards(3L);

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().hash(TIP_HASH)));

      assertThat(response.getBlockIdentifier().getHash()).isEqualTo(TIP_HASH);
      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("3");
    }

    @Test
    void byIndexAndHash() {
      when(ledgerBlockService.findBlockIdentifier(TIP, TIP_HASH)).thenReturn(Optional.of(tipBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenRewards(4L);

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(TIP).hash(TIP_HASH)));

      assertThat(response.getBlockIdentifier().getIndex()).isEqualTo(TIP);
      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("4");
    }
  }

  @Nested
  @DisplayName("stake address, block identifier of a past block")
  class AtAPastBlock {

    @Test
    void byIndexIsRejectedWithoutQueryingTheNode() {
      when(ledgerBlockService.findBlockIdentifier(PAST, null)).thenReturn(Optional.of(pastBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(PAST))))
          .isInstanceOfSatisfying(ApiException.class,
              e -> assertThat(e.getError().getCode()).isEqualTo(STAKE_HISTORICAL_BALANCE_NOT_SUPPORTED));

      verify(ledgerAccountService, never()).findWithdrawableReward(anyString(), anyLong());
    }

    @Test
    void byHashIsRejected() {
      when(ledgerBlockService.findBlockIdentifier(null, PAST_HASH)).thenReturn(Optional.of(pastBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().hash(PAST_HASH))))
          .isInstanceOfSatisfying(ApiException.class,
              e -> assertThat(e.getError().getCode()).isEqualTo(STAKE_HISTORICAL_BALANCE_NOT_SUPPORTED));

      verify(ledgerAccountService, never()).findWithdrawableReward(anyString(), anyLong());
    }

    @ParameterizedTest(name = "{0} block(s) below the tip")
    @ValueSource(longs = {1, 2, 2160, 129_600})
    void anyBlockBelowTheTipIsRejected(long depth) {
      BlockIdentifierExtended requested = block(TIP - depth, "hash-" + depth);
      when(ledgerBlockService.findBlockIdentifier(TIP - depth, null)).thenReturn(Optional.of(requested));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(TIP - depth))))
          .isInstanceOfSatisfying(ApiException.class,
              e -> assertThat(e.getError().getCode()).isEqualTo(STAKE_HISTORICAL_BALANCE_NOT_SUPPORTED));
    }

    @Test
    void theErrorIsNotRetriableAndNamesBothBlocks() {
      when(ledgerBlockService.findBlockIdentifier(PAST, null)).thenReturn(Optional.of(pastBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(PAST))))
          .isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getError().isRetriable()).isFalse();
            assertThat(e.getError().getMessage())
                .isEqualTo("Requested block has expired for a stake address balance: historical reward balances are not supported yet");
            Details details = e.getError().getDetails();
            assertThat(details.getMessage())
                .isEqualTo("Requested block 90 is no longer the tip (current tip 100). Only the current reward balance"
                    + " is known: request the current tip, or omit block_identifier for the current balance.");
          });
    }

    @Test
    void looksUpOnlyTheRequestedBlockAndTheTip() {
      when(ledgerBlockService.findBlockIdentifier(PAST, null)).thenReturn(Optional.of(pastBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      AccountBalanceRequest pastBlockRequest = request(STAKE_ADDRESS, new PartialBlockIdentifier().index(PAST));

      assertThatThrownBy(() -> accountService.getAccountBalance(pastBlockRequest))
          .isInstanceOf(ApiException.class);

      verify(ledgerBlockService).findBlockIdentifier(PAST, null);
      verify(ledgerBlockService).findLatestBlockIdentifier();
      verifyNoMoreInteractions(ledgerBlockService);
      verifyNoInteractions(ledgerAccountService);
    }
  }

  @Nested
  @DisplayName("stake address, the tip moved on between the client's requests")
  class TipMovedOn {

    private final BlockIdentifierExtended newTipBlock = block(TIP + 1, "newtiphash");

    @Test
    void theBlockThatWasTheTipHasExpired() {
      // the client read TIP from /network/status, then block TIP + 1 arrived before its /account/balance request
      when(ledgerBlockService.findBlockIdentifier(TIP, TIP_HASH)).thenReturn(Optional.of(tipBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(newTipBlock);

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(TIP).hash(TIP_HASH))))
          .isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getError().getCode()).isEqualTo(STAKE_HISTORICAL_BALANCE_NOT_SUPPORTED);
            assertThat(e.getError().getDetails().getMessage())
                .startsWith("Requested block 100 is no longer the tip (current tip 101)");
          });

      verify(ledgerAccountService, never()).findWithdrawableReward(anyString(), anyLong());
    }

    @Test
    void repeatingTheRequestWithTheNewTipIsServed() {
      when(ledgerBlockService.findBlockIdentifier(TIP + 1, null)).thenReturn(Optional.of(newTipBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(newTipBlock);
      givenRewards(5L);

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(TIP + 1)));

      assertThat(response.getBlockIdentifier().getIndex()).isEqualTo(TIP + 1);
      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("5");
    }
  }

  @Nested
  @DisplayName("stake address, unknown block")
  class UnknownBlock {

    @Test
    void reportsBlockNotFoundFirst() {
      when(ledgerBlockService.findBlockIdentifier(12_345L, null)).thenReturn(Optional.empty());

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(12_345L))))
          .isInstanceOfSatisfying(ApiException.class,
              e -> assertThat(e.getError().getCode()).isEqualTo(BLOCK_NOT_FOUND));

      verify(ledgerAccountService, never()).findWithdrawableReward(anyString(), anyLong());
      verify(ledgerBlockService, never()).findLatestBlockIdentifier();
    }
  }

  @Nested
  @DisplayName("payment address (unchanged)")
  class PaymentAddress {

    @Test
    void aPastBlockIsStillServedFromTheUtxos() {
      when(ledgerBlockService.findBlockIdentifier(PAST, null)).thenReturn(Optional.of(pastBlock));
      when(ledgerAccountService.findBalanceByAddressAndBlock(PAYMENT_ADDRESS, PAST)).thenReturn(List.of(
          AddressBalance.builder().address(PAYMENT_ADDRESS).unit("lovelace").number(PAST)
              .quantity(BigInteger.valueOf(42)).build()));

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(PAYMENT_ADDRESS, new PartialBlockIdentifier().index(PAST)));

      assertThat(response.getBlockIdentifier().getIndex()).isEqualTo(PAST);
      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("42");
      verify(ledgerAccountService, never()).findWithdrawableReward(anyString(), anyLong());
      verify(ledgerBlockService, never()).findLatestBlockIdentifier();
    }
  }

  private void givenRewards(long lovelace) {
    when(ledgerAccountService.findWithdrawableReward(eq(STAKE_ADDRESS), anyLong()))
        .thenReturn(new WithdrawableReward(500, true, BigInteger.valueOf(lovelace)));
  }

  private static AccountBalanceRequest request(String address, PartialBlockIdentifier blockIdentifier) {
    return AccountBalanceRequest.builder()
        .accountIdentifier(AccountIdentifier.builder().address(address).build())
        .blockIdentifier(blockIdentifier)
        .build();
  }

  private static BlockIdentifierExtended block(long number, String hash) {
    return BlockIdentifierExtended.builder().number(number).hash(hash).slot(number * 20).blockTimeInSeconds(number)
        .build();
  }

}
