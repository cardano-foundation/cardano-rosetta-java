package org.cardanofoundation.rosetta.api.mempool.service;

import java.math.BigInteger;
import java.util.List;

import com.bloxbean.cardano.client.exception.CborSerializationException;
import com.bloxbean.cardano.client.transaction.spec.Asset;
import com.bloxbean.cardano.client.transaction.spec.MultiAsset;
import com.bloxbean.cardano.client.transaction.spec.Transaction;
import com.bloxbean.cardano.client.transaction.spec.TransactionBody;
import com.bloxbean.cardano.client.transaction.spec.TransactionInput;
import com.bloxbean.cardano.client.transaction.spec.TransactionOutput;
import com.bloxbean.cardano.client.transaction.spec.TransactionWitnessSet;
import com.bloxbean.cardano.client.transaction.spec.Value;

/** Builds raw transaction CBOR as the node's mempool returns it. */
final class MempoolTestTransactions {

  static final String ADDRESS =
      "addr_test1zqvca3jpwpvrtd0fvexseqs55em0zg0zkr26hzs7e0qw6w9mgrc6v3au3rqm66mn3kuwke340kfxga82tl7kh2nke8asgpvgzg";
  static final String POLICY_ID = "b0d07d45fe9514f80213f4020e5a61241458be626841cde717cb38a7";
  /** "token" as hex. */
  static final String ASSET_NAME_HEX = "746f6b656e";

  private MempoolTestTransactions() {
  }

  static TransactionInput input(String txHash, int index) {
    return TransactionInput.builder().transactionId(txHash).index(index).build();
  }

  static TransactionOutput adaOutput(long lovelace) {
    return TransactionOutput.builder()
        .address(ADDRESS)
        .value(Value.builder().coin(BigInteger.valueOf(lovelace)).build())
        .build();
  }

  static TransactionOutput tokenOutput(long lovelace, long tokens) {
    MultiAsset multiAsset = MultiAsset.builder()
        .policyId(POLICY_ID)
        .assets(List.of(new Asset("0x" + ASSET_NAME_HEX, BigInteger.valueOf(tokens))))
        .build();
    return TransactionOutput.builder()
        .address(ADDRESS)
        .value(Value.builder().coin(BigInteger.valueOf(lovelace)).multiAssets(List.of(multiAsset)).build())
        .build();
  }

  static byte[] transaction(List<TransactionInput> inputs, List<TransactionOutput> outputs, long fee,
      boolean valid) {
    TransactionBody body = TransactionBody.builder()
        .inputs(inputs)
        .outputs(outputs)
        .fee(BigInteger.valueOf(fee))
        .build();
    try {
      return Transaction.builder().body(body).witnessSet(new TransactionWitnessSet()).isValid(valid).build()
          .serialize();
    } catch (CborSerializationException e) {
      throw new IllegalStateException(e);
    }
  }

}
