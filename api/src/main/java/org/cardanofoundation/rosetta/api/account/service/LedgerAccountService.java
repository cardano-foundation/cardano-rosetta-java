package org.cardanofoundation.rosetta.api.account.service;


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

  List<Utxo> findUtxoByAddressAndCurrency(String address, List<CurrencyRequest> currencies);

}
