package org.cardanofoundation.rosetta.api.mempool.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import org.openapitools.client.api.MempoolApi;
import org.openapitools.client.model.MempoolResponse;
import org.openapitools.client.model.MempoolTransactionRequest;
import org.openapitools.client.model.MempoolTransactionResponse;
import org.openapitools.client.model.NetworkRequest;

import org.cardanofoundation.rosetta.api.mempool.service.MempoolService;
import org.cardanofoundation.rosetta.api.network.service.NetworkService;

@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(name = "cardano.rosetta.MEMPOOL_ENABLED", havingValue = "true")
public class MempoolApiImplementation implements MempoolApi {

  private final MempoolService mempoolService;
  private final NetworkService networkService;

  @Override
  public ResponseEntity<MempoolResponse> mempool(NetworkRequest networkRequest) {
    networkService.verifyNetworkRequest(networkRequest.getNetworkIdentifier());

    return ResponseEntity.ok(MempoolResponse.builder()
        .transactionIdentifiers(mempoolService.getCurrentTransactionIdentifiers())
        .build());
  }

  @Override
  public ResponseEntity<MempoolTransactionResponse> mempoolTransaction(MempoolTransactionRequest request) {
    networkService.verifyNetworkRequest(request.getNetworkIdentifier());

    return ResponseEntity.ok(MempoolTransactionResponse.builder()
        .transaction(mempoolService.getTransaction(request.getTransactionIdentifier().getHash()))
        .build());
  }

}
