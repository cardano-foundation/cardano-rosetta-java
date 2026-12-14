package org.cardanofoundation.rosetta.api.account.service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.openapitools.client.model.*;

import org.cardanofoundation.rosetta.api.account.mapper.AccountMapper;
import org.cardanofoundation.rosetta.api.account.mapper.AddressBalanceMapper;
import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.account.model.domain.Utxo;
import org.cardanofoundation.rosetta.api.account.model.repository.StakeRewardRepository;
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
  private final StakeRewardRepository stakeRewardRepository;

  /** Spike: answer stake-address balances from the indexer's adapot reward history, at any retained block. */
  @Value("${cardano.rosetta.ADAPOT_ENABLED:false}")
  private boolean adapotEnabled;

  @Value("${cardano.rosetta.REMOVE_SPENT_UTXOS:true}")
  private boolean removeSpentUtxos;

  @Value("${cardano.rosetta.REMOVE_SPENT_UTXOS_LAST_BLOCKS_GRACE_COUNT:129600}")
  private long removeSpentUtxosGraceBlocks = 129_600;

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
              if (isStakeAddress(address) && adapotEnabled) {
                balances = List.of(stakeBalanceFromRewardHistory(address, number, hash, blockDto));
              } else if (isStakeAddress(address)) {
                ensureStakeBalanceIsRequestedAtTip(number, hash, blockDto);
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
   * A stake address's balance comes from the node's current ledger state (its withdrawable rewards now), so it is
   * only correct for the tip. A request for any other block is rejected instead of answered with today's balance
   * labelled as that block's.
   */
  private void ensureStakeBalanceIsRequestedAtTip(@Nullable Long number,
                                                  @Nullable String hash,
                                                  BlockIdentifierExtended requestedBlock) {
    if (number == null && hash == null) {
      return; // no block identifier: the tip was resolved
    }
    long tip = ledgerBlockService.findLatestBlockIdentifier().getNumber();
    if (requestedBlock.getNumber() != tip) {
      throw ExceptionFactory.stakeAddressHistoricalBalanceNotSupported(requestedBlock.getNumber(), tip);
    }
  }

  /**
   * Stake-address balance at {@code block} from the adapot reward history (no node query). With spent-UTxO pruning,
   * withdrawn rewards are pruned after the same window, so blocks older than that window are rejected rather than
   * answered with an incomplete balance.
   */
  private AddressBalance stakeBalanceFromRewardHistory(String address,
                                                       @Nullable Long number,
                                                       @Nullable String hash,
                                                       BlockIdentifierExtended block) {
    boolean blockRequested = number != null || hash != null;
    if (blockRequested && removeSpentUtxos) {
      long tip = ledgerBlockService.findLatestBlockIdentifier().getNumber();
      if (block.getNumber() < tip - removeSpentUtxosGraceBlocks) {
        throw ExceptionFactory.stakeAddressHistoricalBalanceNotSupported(block.getNumber(), tip);
      }
    }
    var rewards = stakeRewardRepository.findWithdrawableRewardsAtBlock(address, block.getNumber());

    return balanceMapper.convertToAdaAddressBalance(
        StakeAccountInfo.builder().stakeAddress(address).withdrawableAmount(rewards).build(), block.getNumber());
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
