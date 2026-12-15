package org.cardanofoundation.rosetta.api.mempool.service;

import java.util.List;

import org.openapitools.client.model.Transaction;
import org.openapitools.client.model.TransactionIdentifier;

public interface MempoolService {

  List<TransactionIdentifier> getCurrentTransactionIdentifiers();

  /**
   * The mempool transaction with this hash, as Rosetta operations (without operation status, as the Rosetta spec
   * requires for transactions that are not in a block).
   */
  Transaction getTransaction(String txHash);

}
