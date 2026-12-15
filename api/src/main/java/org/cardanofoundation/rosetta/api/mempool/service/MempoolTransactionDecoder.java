package org.cardanofoundation.rosetta.api.mempool.service;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

import com.bloxbean.cardano.client.exception.CborDeserializationException;
import com.bloxbean.cardano.client.transaction.spec.MultiAsset;
import com.bloxbean.cardano.client.transaction.spec.Transaction;
import com.bloxbean.cardano.client.transaction.spec.TransactionBody;
import com.bloxbean.cardano.client.transaction.spec.TransactionInput;
import com.bloxbean.cardano.client.transaction.spec.TransactionOutput;
import com.bloxbean.cardano.client.util.HexUtil;
import com.bloxbean.cardano.client.transaction.util.TransactionUtil;

import org.cardanofoundation.rosetta.api.account.model.domain.Amt;
import org.cardanofoundation.rosetta.api.account.model.domain.Utxo;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockTx;
import org.cardanofoundation.rosetta.common.exception.ExceptionFactory;
import org.cardanofoundation.rosetta.common.util.Constants;

/**
 * Decodes a transaction from the node's mempool (raw transaction CBOR, as returned by the local-tx-monitor
 * mini-protocol) into the {@link BlockTx} domain object used by {@code /block/transaction}, so a mempool transaction
 * is mapped to Rosetta operations by the same mapper as an included one.
 *
 * <p>Inputs only carry their reference (tx hash, index); their address and amounts are filled in from
 * {@code address_utxo} by the caller, as for blocks. Outputs carry address, lovelace and native assets.
 * Certificates, withdrawals and votes are not decoded yet (spike).</p>
 */
public final class MempoolTransactionDecoder {

  private MempoolTransactionDecoder() {
  }

  /** The transaction hash of raw transaction CBOR (blake2b-256 of its body). */
  public static String txHash(byte[] txBytes) {
    return TransactionUtil.getTxHash(txBytes);
  }

  public static BlockTx decode(byte[] txBytes) {
    Transaction transaction;
    try {
      transaction = Transaction.deserialize(txBytes);
    } catch (CborDeserializationException | RuntimeException e) {
      throw ExceptionFactory.cantDecodeMempoolTransaction();
    }
    TransactionBody body = transaction.getBody();
    String hash = txHash(txBytes);

    List<Utxo> inputs = body.getInputs().stream()
        .map(MempoolTransactionDecoder::toInput)
        .toList();
    List<Utxo> outputs = new ArrayList<>();
    for (int index = 0; index < body.getOutputs().size(); index++) {
      outputs.add(toOutput(hash, index, body.getOutputs().get(index)));
    }

    return BlockTx.builder()
        .hash(hash)
        .fee(body.getFee() == null ? "0" : body.getFee().toString())
        .size((long) txBytes.length)
        .invalid(!transaction.isValid())
        .inputs(inputs)
        .outputs(outputs)
        .stakeRegistrations(List.of())
        .stakePoolDelegations(List.of())
        .dRepDelegations(List.of())
        .governancePoolVotes(List.of())
        .poolRegistrations(List.of())
        .poolRetirements(List.of())
        .withdrawals(List.of())
        .build();
  }

  private static Utxo toInput(TransactionInput input) {
    return Utxo.builder().txHash(input.getTransactionId()).outputIndex(input.getIndex()).build();
  }

  private static Utxo toOutput(String txHash, int index, TransactionOutput output) {
    List<Amt> amounts = new ArrayList<>();
    BigInteger coin = output.getValue().getCoin() == null ? BigInteger.ZERO : output.getValue().getCoin();
    amounts.add(Amt.builder().unit(Constants.LOVELACE).quantity(coin).build());
    List<MultiAsset> multiAssets = output.getValue().getMultiAssets();
    if (multiAssets != null) {
      multiAssets.forEach(multiAsset -> multiAsset.getAssets().forEach(asset -> amounts.add(Amt.builder()
          .unit(multiAsset.getPolicyId() + HexUtil.encodeHexString(asset.getNameAsBytes()))
          .policyId(multiAsset.getPolicyId())
          .quantity(asset.getValue())
          .build())));
    }

    return Utxo.builder()
        .txHash(txHash)
        .outputIndex(index)
        .ownerAddr(output.getAddress())
        .amounts(amounts)
        .build();
  }

}
