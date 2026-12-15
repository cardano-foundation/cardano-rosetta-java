package org.cardanofoundation.rosetta.api.mempool.service;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.bloxbean.cardano.client.transaction.spec.Transaction;
import com.bloxbean.cardano.client.transaction.util.TransactionUtil;
import com.bloxbean.cardano.client.util.HexUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import org.cardanofoundation.rosetta.api.account.model.domain.Amt;
import org.cardanofoundation.rosetta.api.account.model.domain.Utxo;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockTx;
import org.cardanofoundation.rosetta.common.exception.ApiException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.cardanofoundation.rosetta.api.mempool.service.MempoolTestTransactions.*;
import static org.cardanofoundation.rosetta.common.util.RosettaConstants.RosettaErrorType.CANT_DECODE_MEMPOOL_TRANSACTION;

class MempoolTransactionDecoderTest {

  private static final String SPENT_TX = "47f2a85b713bcf587bd46896da628fd80c268665d9b86050a6a8cf9030c5b8d3";

  @Nested
  class RealTransaction {

    @Test
    void decodesASignedPreprodTransactionLikeCardanoClientLib() throws Exception {
      byte[] txBytes = signedTransactionFromSubmitFixture();
      Transaction expected = Transaction.deserialize(txBytes);

      BlockTx tx = MempoolTransactionDecoder.decode(txBytes);

      assertThat(tx.getHash()).isEqualTo(TransactionUtil.getTxHash(txBytes));
      assertThat(tx.getSize()).isEqualTo(txBytes.length);
      assertThat(tx.getFee()).isEqualTo(expected.getBody().getFee().toString());
      assertThat(tx.isInvalid()).isFalse();
      assertThat(tx.getInputs()).extracting(Utxo::getTxHash, Utxo::getOutputIndex)
          .containsExactlyElementsOf(expected.getBody().getInputs().stream()
              .map(i -> org.assertj.core.groups.Tuple.tuple(i.getTransactionId(), i.getIndex())).toList());
      assertThat(tx.getOutputs()).hasSize(expected.getBody().getOutputs().size());
      for (int i = 0; i < tx.getOutputs().size(); i++) {
        Utxo output = tx.getOutputs().get(i);
        assertThat(output.getTxHash()).isEqualTo(tx.getHash());
        assertThat(output.getOutputIndex()).isEqualTo(i);
        assertThat(output.getOwnerAddr()).isEqualTo(expected.getBody().getOutputs().get(i).getAddress());
        assertThat(output.getAmounts().getFirst().getQuantity())
            .isEqualTo(expected.getBody().getOutputs().get(i).getValue().getCoin());
      }
    }

    private static byte[] signedTransactionFromSubmitFixture() throws IOException {
      String json = Files.readString(Path.of("src/test/resources/testdata/construction/submit/submit.json"));
      return HexUtil.decodeHexString(new ObjectMapper().readTree(json).get("signed_transaction").asText());
    }
  }

  @Nested
  class Values {

    @Test
    void outputsCarryLovelaceThenNativeAssetsWithPolicyIdPlusHexNameAsUnit() {
      byte[] txBytes = transaction(List.of(input(SPENT_TX, 0)), List.of(tokenOutput(2_000_000, 42)), 170_000, true);

      Utxo output = MempoolTransactionDecoder.decode(txBytes).getOutputs().getFirst();

      assertThat(output.getAmounts()).extracting(Amt::getUnit, Amt::getPolicyId, Amt::getQuantity)
          .containsExactly(
              org.assertj.core.groups.Tuple.tuple("lovelace", null, BigInteger.valueOf(2_000_000)),
              org.assertj.core.groups.Tuple.tuple(POLICY_ID + ASSET_NAME_HEX, POLICY_ID, BigInteger.valueOf(42)));
    }

    @Test
    void inputsOnlyCarryTheirReference() {
      byte[] txBytes = transaction(List.of(input(SPENT_TX, 3)), List.of(adaOutput(1_000_000)), 170_000, true);

      Utxo in = MempoolTransactionDecoder.decode(txBytes).getInputs().getFirst();

      assertThat(in.getTxHash()).isEqualTo(SPENT_TX);
      assertThat(in.getOutputIndex()).isEqualTo(3);
      assertThat(in.getOwnerAddr()).isNull();
      assertThat(in.getAmounts()).isEmpty();
    }

    @Test
    void aTransactionMarkedInvalidIsDecodedAsInvalid() {
      byte[] txBytes = transaction(List.of(input(SPENT_TX, 0)), List.of(adaOutput(1_000_000)), 170_000, false);

      assertThat(MempoolTransactionDecoder.decode(txBytes).isInvalid()).isTrue();
    }

    @Test
    void certificatesWithdrawalsAndVotesAreEmptyLists() {
      BlockTx tx = MempoolTransactionDecoder.decode(
          transaction(List.of(input(SPENT_TX, 0)), List.of(adaOutput(1_000_000)), 170_000, true));

      assertThat(tx.getStakeRegistrations()).isEmpty();
      assertThat(tx.getStakePoolDelegations()).isEmpty();
      assertThat(tx.getDRepDelegations()).isEmpty();
      assertThat(tx.getGovernancePoolVotes()).isEmpty();
      assertThat(tx.getPoolRegistrations()).isEmpty();
      assertThat(tx.getPoolRetirements()).isEmpty();
      assertThat(tx.getWithdrawals()).isEmpty();
    }
  }

  @Test
  void bytesThatAreNotATransactionAreRejectedWithTheMempoolDecodeError() {
    assertThatThrownBy(() -> MempoolTransactionDecoder.decode(new byte[] {0x01, 0x02}))
        .isInstanceOf(ApiException.class)
        .satisfies(e -> assertThat(((ApiException) e).getError().getCode())
            .isEqualTo(CANT_DECODE_MEMPOOL_TRANSACTION.getCode()));
  }

}
