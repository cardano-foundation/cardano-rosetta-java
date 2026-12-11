package org.cardanofoundation.rosetta.api.account.service;

import org.openapitools.client.model.AccountBalanceRequest;
import org.openapitools.client.model.AccountBalanceResponse;
import org.openapitools.client.model.AccountCoinsRequest;
import org.openapitools.client.model.AccountCoinsResponse;

public interface AccountService {

  AccountBalanceResponse getAccountBalance(AccountBalanceRequest accountBalanceRequest);

  AccountCoinsResponse getAccountCoins(AccountCoinsRequest accountCoinsResponse);

  /**
   * Validates the request like {@link #getAccountCoins} and then writes the response to {@code out} while reading
   * the coins, instead of returning it. Validation errors are thrown before anything is written.
   */
  void streamAccountCoins(AccountCoinsRequest accountCoinsRequest, java.io.OutputStream out) throws java.io.IOException;

}
