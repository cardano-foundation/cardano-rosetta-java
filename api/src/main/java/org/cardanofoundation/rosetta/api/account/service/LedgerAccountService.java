package org.cardanofoundation.rosetta.api.account.service;

import org.cardanofoundation.rosetta.api.account.model.repository.StakeRewardRepository;


import java.util.List;

import org.openapitools.client.model.CurrencyRequest;

import org.cardanofoundation.rosetta.api.account.model.domain.AddressBalance;
import org.cardanofoundation.rosetta.api.account.model.domain.Utxo;

/**
 * Exposes functions to access chain data that has been indexed according to Rosetta API needs.
 */
public interface LedgerAccountService {

  List<AddressBalance> findBalanceByAddressAndBlock(String address, Long number);

  /** The balance of an address at a block from its unspent outputs only (never from the balance aggregate). */
  List<AddressBalance> sumUnspentOutputs(String address, long number);

  /** The withdrawable reward balance of a stake address at a block, from yaci-store's ledger state (adapot). */
  StakeRewardRepository.WithdrawableReward findWithdrawableReward(String stakeAddress, long number);

  List<Utxo> findUtxoByAddressAndCurrency(String address, List<CurrencyRequest> currencies);

}
