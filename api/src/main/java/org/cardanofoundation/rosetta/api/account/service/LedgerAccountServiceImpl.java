package org.cardanofoundation.rosetta.api.account.service;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.openapitools.client.model.CurrencyRequest;

import org.cardanofoundation.rosetta.api.account.mapper.AddressUtxoEntityToUtxo;
import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.account.model.domain.Amt;
import org.cardanofoundation.rosetta.api.account.model.domain.Utxo;
import org.cardanofoundation.rosetta.api.account.model.entity.AddressUtxoEntity;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressBalanceAggregateRepository;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressUtxoRepository;
import org.cardanofoundation.rosetta.api.account.model.repository.UtxoUnspentAggregateRepository;
import org.cardanofoundation.rosetta.common.util.Formatters;

@Slf4j
@RequiredArgsConstructor
@Component
@Transactional(readOnly = true)
public class LedgerAccountServiceImpl implements LedgerAccountService {

  private final AddressUtxoRepository addressUtxoRepository;
  private final AddressUtxoEntityToUtxo addressUtxoEntityToUtxo;
  private final AddressBalanceAggregateRepository addressBalanceAggregateRepository;
  private final UtxoUnspentAggregateRepository utxoUnspentAggregateRepository;

  @Value("${cardano.rosetta.BALANCE_AGGREGATE_ENABLED:false}")
  private boolean balanceAggregateEnabled;

  @Override
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public List<AddressBalance> findBalanceByAddressAndBlock(String address, Long number) {
    log.debug("Finding balance for address {} at block {}", address, number);
    if (balanceAggregateEnabled) {
      Optional<List<AddressBalance>> aggregated = addressBalanceAggregateRepository.findBalanceAtBlock(address, number);
      if (aggregated.isPresent()) {
        return aggregated.get();
      }
      log.debug("Balance aggregate cannot answer for block {}, summing the unspent outputs", number);
    }
    List<AddressUtxoEntity> unspendUtxosByAddressAndBlock = addressUtxoRepository.findUnspentUtxosByAddressAndBlock(
        address, number);
    return mapAndGroupAddressUtxoEntityToAddressBalance(unspendUtxosByAddressAndBlock);
  }

  private static List<AddressBalance> mapAndGroupAddressUtxoEntityToAddressBalance(
      List<AddressUtxoEntity> unspendUtxosByAddressAndBlock) {
    Map<String, AddressBalance> map = new HashMap<>();
    unspendUtxosByAddressAndBlock.forEach(addressUtxoEntity -> addressUtxoEntity.getAmounts().forEach(amt -> {
      BigInteger quantity = amt.getQuantity();
      if(map.containsKey(amt.getUnit())) {
        quantity = quantity.add(map.get(amt.getUnit()).quantity());
      }
      map.put(amt.getUnit(), AddressBalance.builder()
                      .address(addressUtxoEntity.getOwnerAddr())
                      .unit(amt.getUnit())
                      .number(addressUtxoEntity.getBlockNumber())
                      .quantity(quantity)
              .build());
    }));
    return map.values().stream().toList();
  }

  @Override
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public List<Utxo> findUtxoByAddressAndCurrency(String address, List<CurrencyRequest> currencies) {
    log.debug("Finding UTXOs for address {} with currencies {}", address, currencies);
    if (balanceAggregateEnabled) {
      Optional<List<Utxo>> unspent = utxoUnspentAggregateRepository.findUnspentAtTip(address);
      if (unspent.isPresent()) {
        unspent.get().forEach(utxo -> utxo.setAmounts(filterAmounts(currencies, utxo.getAmounts())));
        return unspent.get();
      }
      log.debug("Unspent-output aggregate cannot answer at the tip, reading address_utxo");
    }
    List<AddressUtxoEntity> addressUtxoEntities = addressUtxoRepository.findunspentUtxosByAddress(address);
    return addressUtxoEntities.stream()
        .map(entity -> createUtxoModel(currencies, entity))
        .toList();
  }

  private Utxo createUtxoModel(List<CurrencyRequest> currencies, AddressUtxoEntity entity) {
    Utxo utxo = addressUtxoEntityToUtxo.toDto(entity);
    utxo.setAmounts(getAmts(currencies, entity));

    return utxo;
  }

  private static List<Amt> getAmts(List<CurrencyRequest> currencies, AddressUtxoEntity entity) {
    return filterAmounts(currencies, entity.getAmounts());
  }

  private static List<Amt> filterAmounts(List<CurrencyRequest> currencies, List<Amt> amounts) {
    return currencies.isEmpty()
        ? amounts.stream().toList()
        : amounts.stream()
            .filter(amt -> isAmountMatchesCurrency(currencies, amt))
            .toList();
  }

  private static boolean isAmountMatchesCurrency(List<CurrencyRequest> currencies, Amt amt) {
    return currencies.stream()
        .anyMatch(currency -> {
          String currencyUnit = Formatters.isEmptyHexString(currency.getSymbol()) ?
              currency.getMetadata().getPolicyId() :
              currency.getMetadata().getPolicyId() + currency.getSymbol();
          return currencyUnit.equals(amt.getUnit());
        });
  }

}
