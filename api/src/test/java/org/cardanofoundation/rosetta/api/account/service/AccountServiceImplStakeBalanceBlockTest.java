package org.cardanofoundation.rosetta.api.account.service;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;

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

import org.cardanofoundation.rosetta.api.account.mapper.AccountMapperImpl;
import org.cardanofoundation.rosetta.api.account.mapper.AccountMapperUtil;
import org.cardanofoundation.rosetta.api.account.mapper.AddressBalanceMapperImpl;
import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockIdentifierExtended;
import org.cardanofoundation.rosetta.api.block.service.LedgerBlockService;
import org.cardanofoundation.rosetta.api.common.mapper.TokenRegistryMapperImpl;
import org.cardanofoundation.rosetta.api.common.service.TokenRegistryService;
import org.cardanofoundation.rosetta.client.YaciHttpGateway;
import org.cardanofoundation.rosetta.client.model.domain.StakeAccountInfo;
import org.cardanofoundation.rosetta.common.exception.ApiException;
import org.cardanofoundation.rosetta.common.exception.Details;
import org.cardanofoundation.rosetta.common.mapper.DataMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * A stake address's balance is its current withdrawable rewards (the node's current ledger state). When the client
 * explicitly asks for it at a block, {@code /account/balance} serves it only if nothing changed the reward balance
 * since that block (same epoch as the tip, no later withdrawal), and otherwise rejects it naming the blocks it can be
 * given for (issue #953).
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
  private static final long OLD = 70L;
  private static final long EPOCH_START = 80L;
  private static final long EPOCH_START_SLOT = slotOf(EPOCH_START);

  private static final int STAKE_BALANCE_NOT_AVAILABLE_AT_BLOCK = 5068;
  private static final int BLOCK_NOT_FOUND = 4001;

  @Mock private LedgerAccountService ledgerAccountService;
  @Mock private LedgerBlockService ledgerBlockService;
  @Mock private YaciHttpGateway yaciHttpGateway;
  @Mock private TokenRegistryService tokenRegistryService;

  private AccountServiceImpl accountService;

  private final BlockIdentifierExtended tipBlock = block(TIP, TIP_HASH);
  private final BlockIdentifierExtended pastBlock = block(PAST, PAST_HASH);
  private final BlockIdentifierExtended oldBlock = block(OLD, "oldhash");

  @BeforeEach
  void setUp() {
    lenient().when(tokenRegistryService.fetchMetadataForAddressBalances(any())).thenReturn(Collections.emptyMap());
    DataMapper dataMapper = new DataMapper(new TokenRegistryMapperImpl());
    accountService = new AccountServiceImpl(ledgerAccountService, ledgerBlockService,
        new AccountMapperImpl(new AccountMapperUtil(dataMapper)), yaciHttpGateway, new AddressBalanceMapperImpl(),
        tokenRegistryService);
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
  @DisplayName("stake address, past block in the tip's epoch")
  class PastBlockInTheTipEpoch {

    @Test
    void isServedWhenNothingChangedTheBalanceSince() {
      when(ledgerBlockService.findBlockIdentifier(PAST, null)).thenReturn(Optional.of(pastBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenTipEpochStartSlot();
      givenLatestWithdrawalAfterSlot(slotOf(PAST), null);
      givenRewards(5_000_000L);

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(PAST)));

      assertThat(response.getBlockIdentifier().getIndex()).isEqualTo(PAST);
      assertThat(response.getBlockIdentifier().getHash()).isEqualTo(PAST_HASH);
      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("5000000");
    }

    @Test
    void isServedByHash() {
      when(ledgerBlockService.findBlockIdentifier(null, PAST_HASH)).thenReturn(Optional.of(pastBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenTipEpochStartSlot();
      givenLatestWithdrawalAfterSlot(slotOf(PAST), null);
      givenRewards(6L);

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().hash(PAST_HASH)));

      assertThat(response.getBlockIdentifier().getHash()).isEqualTo(PAST_HASH);
      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("6");
    }

    @Test
    void isRejectedAfterALaterWithdrawalWithoutQueryingTheNode() {
      when(ledgerBlockService.findBlockIdentifier(PAST, null)).thenReturn(Optional.of(pastBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenTipEpochStartSlot();
      givenLatestWithdrawalAfterSlot(slotOf(PAST), 95L);

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(PAST))))
          .isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getError().getCode()).isEqualTo(STAKE_BALANCE_NOT_AVAILABLE_AT_BLOCK);
            assertThat(e.getError().getDetails().getMessage())
                .contains("Requested block " + PAST)
                .contains("changed at block 95 (reward withdrawal)")
                .contains("available for blocks 95 to " + TIP + " (tip)");
          });

      verifyNoInteractions(yaciHttpGateway);
      verify(ledgerBlockService, never()).findFirstBlockNumberFromSlot(EPOCH_START_SLOT);
    }

    @Test
    void isServedAtTheBlockOfTheLatestWithdrawal() {
      BlockIdentifierExtended withdrawalBlock = block(95L, "withdrawalhash");
      when(ledgerBlockService.findBlockIdentifier(95L, null)).thenReturn(Optional.of(withdrawalBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenTipEpochStartSlot();
      givenLatestWithdrawalAfterSlot(slotOf(95L), null);
      givenRewards(8L);

      AccountBalanceResponse response = accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(95L)));

      assertThat(response.getBlockIdentifier().getIndex()).isEqualTo(95L);
      assertThat(response.getBalances().getFirst().getValue()).isEqualTo("8");
    }
  }

  @Nested
  @DisplayName("stake address, block in an earlier epoch")
  class BlockInAnEarlierEpoch {

    @Test
    void isRejectedNamingTheStartOfTheTipEpoch() {
      when(ledgerBlockService.findBlockIdentifier(OLD, null)).thenReturn(Optional.of(oldBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenTipEpochStartSlot();
      givenLatestWithdrawalAfterSlot(EPOCH_START_SLOT - 1, null);
      when(ledgerBlockService.findFirstBlockNumberFromSlot(EPOCH_START_SLOT)).thenReturn(Optional.of(EPOCH_START));

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(OLD))))
          .isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getError().getCode()).isEqualTo(STAKE_BALANCE_NOT_AVAILABLE_AT_BLOCK);
            assertThat(e.getError().getDetails().getMessage())
                .contains("changed at block " + EPOCH_START + " (start of the current epoch, rewards distributed)")
                .contains("available for blocks " + EPOCH_START + " to " + TIP);
          });

      verifyNoInteractions(yaciHttpGateway);
    }

    @Test
    void namesAWithdrawalAfterTheEpochStart() {
      when(ledgerBlockService.findBlockIdentifier(OLD, null)).thenReturn(Optional.of(oldBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenTipEpochStartSlot();
      givenLatestWithdrawalAfterSlot(EPOCH_START_SLOT - 1, 85L);

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(OLD))))
          .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getError().getDetails().getMessage())
              .contains("changed at block 85 (reward withdrawal)")
              .contains("available for blocks 85 to " + TIP));
    }

    @Test
    void searchesWithdrawalsOnlyFromTheEpochStart() {
      when(ledgerBlockService.findBlockIdentifier(OLD, null)).thenReturn(Optional.of(oldBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenTipEpochStartSlot();
      givenLatestWithdrawalAfterSlot(EPOCH_START_SLOT - 1, null);
      when(ledgerBlockService.findFirstBlockNumberFromSlot(EPOCH_START_SLOT)).thenReturn(Optional.of(EPOCH_START));

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(OLD))))
          .isInstanceOf(ApiException.class);

      // withdrawals between the requested block and the epoch start are covered by the epoch start, and an
      // unbounded search is slow for addresses with millions of withdrawals
      verify(ledgerBlockService).findLatestRewardWithdrawalBlock(STAKE_ADDRESS, EPOCH_START_SLOT - 1);
    }

    @Test
    void theErrorIsNotRetriableAndSaysHistoricalRewardsAreNotSupported() {
      when(ledgerBlockService.findBlockIdentifier(OLD, null)).thenReturn(Optional.of(oldBlock));
      when(ledgerBlockService.findLatestBlockIdentifier()).thenReturn(tipBlock);
      givenTipEpochStartSlot();
      givenLatestWithdrawalAfterSlot(EPOCH_START_SLOT - 1, null);
      when(ledgerBlockService.findFirstBlockNumberFromSlot(EPOCH_START_SLOT)).thenReturn(Optional.of(EPOCH_START));

      assertThatThrownBy(() -> accountService.getAccountBalance(
          request(STAKE_ADDRESS, new PartialBlockIdentifier().index(OLD))))
          .isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getError().isRetriable()).isFalse();
            assertThat(e.getError().getMessage()).isEqualTo(
                "Stake address balance is not available at the requested block: "
                    + "historical reward balances are not supported yet");
            Details details = e.getError().getDetails();
            assertThat(details.getMessage()).contains("omit block_identifier for the current balance");
          });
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

      verifyNoInteractions(yaciHttpGateway);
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
      verifyNoInteractions(yaciHttpGateway);
      verify(ledgerBlockService, never()).findLatestBlockIdentifier();
    }
  }

  private void givenTipEpochStartSlot() {
    when(ledgerBlockService.findEpochStartSlot(TIP)).thenReturn(Optional.of(EPOCH_START_SLOT));
  }

  private void givenLatestWithdrawalAfterSlot(long slot, @Nullable Long withdrawalBlock) {
    when(ledgerBlockService.findLatestRewardWithdrawalBlock(STAKE_ADDRESS, slot))
        .thenReturn(Optional.ofNullable(withdrawalBlock));
  }

  private void givenRewards(long lovelace) {
    when(yaciHttpGateway.getStakeAccountRewards(STAKE_ADDRESS)).thenReturn(StakeAccountInfo.builder()
        .stakeAddress(STAKE_ADDRESS)
        .withdrawableAmount(BigInteger.valueOf(lovelace))
        .controlledAmount(BigInteger.valueOf(lovelace))
        .build());
  }

  private static AccountBalanceRequest request(String address, PartialBlockIdentifier blockIdentifier) {
    return AccountBalanceRequest.builder()
        .accountIdentifier(AccountIdentifier.builder().address(address).build())
        .blockIdentifier(blockIdentifier)
        .build();
  }

  private static BlockIdentifierExtended block(long number, String hash) {
    return BlockIdentifierExtended.builder().number(number).hash(hash).slot(slotOf(number)).blockTimeInSeconds(number)
        .build();
  }

  private static long slotOf(long blockNumber) {
    return blockNumber * 20;
  }

}
