package org.cardanofoundation.rosetta.api.account.controller;

import java.io.IOException;
import java.io.UncheckedIOException;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.openapitools.client.api.AccountApi;
import org.openapitools.client.model.AccountBalanceRequest;
import org.openapitools.client.model.AccountBalanceResponse;
import org.openapitools.client.model.AccountCoinsRequest;
import org.openapitools.client.model.AccountCoinsResponse;

import org.cardanofoundation.rosetta.api.account.service.AccountService;
import org.cardanofoundation.rosetta.api.network.service.NetworkService;
import org.cardanofoundation.rosetta.common.exception.ExceptionFactory;

@RestController
@RequiredArgsConstructor
public class AccountApiImplementation implements AccountApi {

  private final AccountService accountService;
  private final NetworkService networkService;

  @Value("${cardano.rosetta.OFFLINE_MODE}")
  private boolean offlineMode;

  /** Spike: write /account/coins while reading the coins instead of building the whole response first. */
  @Value("${cardano.rosetta.COINS_STREAMING_ENABLED:false}")
  private boolean coinsStreamingEnabled;

  @Override
  public ResponseEntity<AccountBalanceResponse> accountBalance(
      @Valid @RequestBody AccountBalanceRequest accountBalanceRequest) {
    if (offlineMode) {
      throw ExceptionFactory.notSupportedInOfflineMode();
    }
    networkService.verifyNetworkRequest(accountBalanceRequest.getNetworkIdentifier());

    return ResponseEntity.ok(accountService.getAccountBalance(accountBalanceRequest));
  }

  @Override
  public ResponseEntity<AccountCoinsResponse> accountCoins(
      @Valid @RequestBody AccountCoinsRequest accountCoinsRequest) {
    if (offlineMode) {
      throw ExceptionFactory.notSupportedInOfflineMode();
    }
    networkService.verifyNetworkRequest(accountCoinsRequest.getNetworkIdentifier());
    if (coinsStreamingEnabled) {
      streamAccountCoins(accountCoinsRequest);
      // A null ResponseEntity tells Spring MVC the response has been written already.
      return null;
    }

    return ResponseEntity.ok(accountService.getAccountCoins(accountCoinsRequest));
  }

  private void streamAccountCoins(AccountCoinsRequest accountCoinsRequest) {
    HttpServletResponse response = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getResponse();
    if (response == null) {
      throw new IllegalStateException("No HTTP response to stream /account/coins to");
    }
    response.setStatus(HttpServletResponse.SC_OK);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    try {
      accountService.streamAccountCoins(accountCoinsRequest, response.getOutputStream());
    } catch (IOException e) {
      throw new UncheckedIOException("Writing the /account/coins response failed", e);
    }
  }

}
