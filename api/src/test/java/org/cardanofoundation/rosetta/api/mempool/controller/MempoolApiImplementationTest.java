package org.cardanofoundation.rosetta.api.mempool.controller;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.openapitools.client.model.MempoolResponse;
import org.openapitools.client.model.MempoolTransactionRequest;
import org.openapitools.client.model.MempoolTransactionResponse;
import org.openapitools.client.model.NetworkIdentifier;
import org.openapitools.client.model.NetworkRequest;
import org.openapitools.client.model.Transaction;
import org.openapitools.client.model.TransactionIdentifier;

import org.cardanofoundation.rosetta.api.mempool.service.MempoolService;
import org.cardanofoundation.rosetta.api.network.service.NetworkService;
import org.cardanofoundation.rosetta.common.exception.ApiException;
import org.cardanofoundation.rosetta.common.exception.ExceptionFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MempoolApiImplementationTest {

  private static final NetworkIdentifier NETWORK = NetworkIdentifier.builder().blockchain("cardano").network("preprod").build();
  private static final TransactionIdentifier TX = TransactionIdentifier.builder().hash("ab".repeat(32)).build();

  private final MempoolService mempoolService = mock(MempoolService.class);
  private final NetworkService networkService = mock(NetworkService.class);
  private final MempoolApiImplementation controller = new MempoolApiImplementation(mempoolService, networkService);

  @Test
  void mempoolReturnsTheIdentifiersOfTheService() {
    when(mempoolService.getCurrentTransactionIdentifiers()).thenReturn(List.of(TX));

    MempoolResponse response = controller.mempool(NetworkRequest.builder().networkIdentifier(NETWORK).build()).getBody();

    assertThat(response).isNotNull();
    assertThat(response.getTransactionIdentifiers()).containsExactly(TX);
  }

  @Test
  void mempoolTransactionReturnsTheTransactionOfTheService() {
    Transaction transaction = Transaction.builder().transactionIdentifier(TX).operations(List.of()).build();
    when(mempoolService.getTransaction(TX.getHash())).thenReturn(transaction);

    MempoolTransactionResponse response = controller.mempoolTransaction(MempoolTransactionRequest.builder()
        .networkIdentifier(NETWORK).transactionIdentifier(TX).build()).getBody();

    assertThat(response).isNotNull();
    assertThat(response.getTransaction()).isSameAs(transaction);
  }

  @Test
  void aWrongNetworkIsRejectedBeforeTheMempoolIsRead() {
    doThrow(ExceptionFactory.networkNotFoundError()).when(networkService).verifyNetworkRequest(NETWORK);

    assertThatThrownBy(() -> controller.mempoolTransaction(MempoolTransactionRequest.builder()
        .networkIdentifier(NETWORK).transactionIdentifier(TX).build()))
        .isInstanceOf(ApiException.class);
    verifyNoInteractions(mempoolService);
  }

}
