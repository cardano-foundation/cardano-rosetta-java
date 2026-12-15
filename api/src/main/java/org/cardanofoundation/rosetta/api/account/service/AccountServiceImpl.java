package org.cardanofoundation.rosetta.api.account.service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.openapitools.client.model.*;

import org.cardanofoundation.rosetta.api.account.mapper.AccountMapper;
import org.cardanofoundation.rosetta.api.account.mapper.AddressBalanceMapper;
import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.account.model.domain.Utxo;
import org.cardanofoundation.rosetta.api.common.model.AssetFingerprint;
import org.cardanofoundation.rosetta.api.common.model.TokenRegistryCurrencyData;
import org.cardanofoundation.rosetta.api.common.service.TokenRegistryService;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockIdentifierExtended;
import org.cardanofoundation.rosetta.api.block.service.LedgerBlockService;
import org.cardanofoundation.rosetta.client.YaciHttpGateway;
import org.cardanofoundation.rosetta.client.model.domain.StakeAccountInfo;
import org.cardanofoundation.rosetta.common.exception.ExceptionFactory;
import org.cardanofoundation.rosetta.common.util.CardanoAddressUtils;
import org.cardanofoundation.rosetta.common.util.Constants;
import org.cardanofoundation.rosetta.common.validation.PolicyIdValidator;
import org.cardanofoundation.rosetta.common.validation.TokenNameValidator;

import static org.cardanofoundation.rosetta.common.util.CardanoAddressUtils.isStakeAddress;


@Service
@Slf4j
@RequiredArgsConstructor
public class AccountServiceImpl implements AccountService {

  private final LedgerAccountService ledgerAccountService;
  private final LedgerBlockService ledgerBlockService;
  private final AccountMapper accountMapper;
  private final YaciHttpGateway yaciHttpGateway;
  private final AddressBalanceMapper balanceMapper;
  private final TokenRegistryService tokenRegistryService;

  @Override
  public AccountBalanceResponse getAccountBalance(AccountBalanceRequest accountBalanceRequest) {
    Long index = null;
    String hash = null;
    String accountAddress = accountBalanceRequest.getAccountIdentifier().getAddress();
    CardanoAddressUtils.verifyAddress(accountAddress);

    PartialBlockIdentifier blockIdentifier = accountBalanceRequest.getBlockIdentifier();
    log.debug("[accountBalance] Looking for block: {} || latest}", blockIdentifier);

    if (Objects.nonNull(blockIdentifier)) {
      index = blockIdentifier.getIndex();
      hash = blockIdentifier.getHash();
    }

    return findBalanceDataByAddressAndBlock(accountAddress, index, hash, accountBalanceRequest.getCurrencies());
  }

  @Override
  public AccountCoinsResponse getAccountCoins(AccountCoinsRequest accountCoinsRequest) {
    CardanoAddressUtils.verifyAddress(accountCoinsRequest.getAccountIdentifier().getAddress());

    String accountAddress = accountCoinsRequest.getAccountIdentifier().getAddress();
    CardanoAddressUtils.verifyAddress(accountAddress);

    List<CurrencyRequest> currencies = accountCoinsRequest.getCurrencies();
//    accountCoinsRequest.getIncludeMempool(); // TODO
    log.debug("[accountCoins] Request received {}", accountCoinsRequest);

    if (Objects.nonNull(currencies)) {
      validateCurrencies(currencies);
    }
    List<CurrencyRequest> currenciesRequested = filterRequestedCurrencies(currencies);
    log.debug("[accountCoins] Filter currency is {}", currenciesRequested);
    BlockIdentifierExtended latestBlock = ledgerBlockService.findLatestBlockIdentifier();
    log.debug("[accountCoins] Latest block is {}", latestBlock);
    List<Utxo> utxos = ledgerAccountService.findUtxoByAddressAndCurrency(accountAddress,
            currenciesRequested);
    log.debug("[accountCoins] found {} Utxos for Address {}", utxos.size(), accountAddress);

    // Extract assets from UTXOs and fetch metadata in single batch call
    Map<AssetFingerprint, TokenRegistryCurrencyData> metadataMap = tokenRegistryService.fetchMetadataForUtxos(utxos);

    return accountMapper.mapToAccountCoinsResponse(latestBlock, utxos, metadataMap);
  }

  private AccountBalanceResponse findBalanceDataByAddressAndBlock(String address,
                                                                  Long number,
                                                                  String hash,
                                                                  List<CurrencyRequest> currencies) {

    return findBlockOrLast(number, hash)
            .map(blockDto -> {
              log.debug("Looking for utxos for address {} and block {}",
                      address,
                      blockDto.getHash()
              );

              List<AddressBalance> balances;
              if (isStakeAddress(address)) {
                ensureStakeBalanceUnchangedSince(address, number, hash, blockDto);
                StakeAccountInfo stakeAccountInfo = yaciHttpGateway.getStakeAccountRewards(address);

                balances = List.of(balanceMapper.convertToAdaAddressBalance(stakeAccountInfo, blockDto.getNumber()));
              } else {
                balances = ledgerAccountService.findBalanceByAddressAndBlock(address, blockDto.getNumber());
              }

              // Extract assets from balances and fetch metadata in single batch call
              Map<AssetFingerprint, TokenRegistryCurrencyData> metadataMap = tokenRegistryService.fetchMetadataForAddressBalances(balances);

              AccountBalanceResponse accountBalanceResponse = accountMapper.mapToAccountBalanceResponse(blockDto, balances, metadataMap);

              if (Objects.nonNull(currencies) && !currencies.isEmpty()) {
                validateCurrencies(currencies);
                List<Amount> accountBalanceResponseAmounts = accountBalanceResponse.getBalances();
                accountBalanceResponseAmounts.removeIf(b -> currencies.stream().noneMatch(c -> c.getSymbol().equals(b.getCurrency().getSymbol())));
                accountBalanceResponse.setBalances(accountBalanceResponseAmounts);
              }

              return accountBalanceResponse;
            })
            .orElseThrow(ExceptionFactory::blockNotFoundException);
  }

  /**
   * Guards a stake address's balance when the <b>client explicitly asks for it at a block</b>: the request carries a
   * {@code block_identifier} with an index or a hash. A request without one (or with an empty one) asks for the
   * current balance, which is always served, and none of these checks run.
   *
   * <p>A stake address's balance is its withdrawable reward balance, read from the node's <i>current</i> ledger
   * state: historical reward balances are not indexed. The current value is still the exact balance at an earlier
   * block if nothing has changed it since. A reward balance only changes
   * <ul>
   *   <li>at an epoch boundary (rewards, refunded governance deposits, treasury withdrawals), and</li>
   *   <li>when the stake address withdraws rewards in a valid transaction.</li>
   * </ul>
   * So the requested block is served when it is in the tip's epoch and the stake address has not withdrawn rewards
   * after it. Otherwise the request is rejected, naming the blocks the balance can be given for, instead of being
   * answered with the current balance labelled as that block's.
   */
  private void ensureStakeBalanceUnchangedSince(String stakeAddress,
                                                @Nullable Long number,
                                                @Nullable String hash,
                                                BlockIdentifierExtended requestedBlock) {
    if (number == null && hash == null) {
      return; // the client did not ask for a block: the current balance at the tip was requested
    }
    BlockIdentifierExtended tip = ledgerBlockService.findLatestBlockIdentifier();
    if (requestedBlock.getNumber() >= tip.getNumber()) {
      return;
    }
    // Without the epoch start only the tip is known to be correct: the requested block counts as an earlier epoch's
    long epochStartSlot = ledgerBlockService.findEpochStartSlot(tip.getNumber()).orElse(tip.getSlot());
    boolean epochBoundaryCrossed = requestedBlock.getSlot() < epochStartSlot;
    // Only withdrawals in the current epoch can matter: the search stays bounded (see findLatestRewardWithdrawalBlock)
    long afterSlot = Math.max(requestedBlock.getSlot(), epochStartSlot - 1);
    Optional<Long> latestWithdrawal = ledgerBlockService.findLatestRewardWithdrawalBlock(stakeAddress, afterSlot);
    if (!epochBoundaryCrossed && latestWithdrawal.isEmpty()) {
      return; // the balance has not changed since the requested block
    }

    // A withdrawal found is in the current epoch, so it is the latest change; otherwise the epoch start is
    long availableFrom;
    String changeReason;
    if (latestWithdrawal.isPresent()) {
      availableFrom = latestWithdrawal.get();
      changeReason = "reward withdrawal";
    } else {
      availableFrom = ledgerBlockService.findFirstBlockNumberFromSlot(epochStartSlot).orElse(tip.getNumber());
      changeReason = "start of the current epoch, rewards distributed";
    }
    throw ExceptionFactory.stakeAddressBalanceNotAvailableAtBlock(requestedBlock.getNumber(), availableFrom,
        changeReason, tip.getNumber());
  }

  private Optional<BlockIdentifierExtended> findBlockOrLast(Long number, String hash) {
    if (number != null || hash != null) {
      return ledgerBlockService.findBlockIdentifier(number, hash);
    }

      return Optional.of(ledgerBlockService.findLatestBlockIdentifier());
    }

  private void validateCurrencies(List<CurrencyRequest> currencies) {
    for (CurrencyRequest currency : currencies) {
      String symbol = currency.getSymbol();
      CurrencyMetadataRequest metadata = currency.getMetadata();
      if (symbol == null) {
        throw ExceptionFactory.invalidTokenNameError("Given name is null");
      }
      TokenNameValidator.validate(symbol);
      if (!symbol.equals(Constants.ADA)
              && (metadata == null || !PolicyIdValidator.isValid(String.valueOf(metadata.getPolicyId())))) {
        String policyId = metadata == null ? null : metadata.getPolicyId();
        throw ExceptionFactory.invalidPolicyIdError("Given policy id is " + policyId);
      }
    }
  }

  private List<CurrencyRequest> filterRequestedCurrencies(List<CurrencyRequest> currencies) {
    boolean isAdaAbsent = Optional.ofNullable(currencies)
            .map(c -> c.stream().map(CurrencyRequest::getSymbol).noneMatch(Constants.ADA::equals))
            .orElse(false);

    return isAdaAbsent ? currencies : Collections.emptyList();
  }

}
