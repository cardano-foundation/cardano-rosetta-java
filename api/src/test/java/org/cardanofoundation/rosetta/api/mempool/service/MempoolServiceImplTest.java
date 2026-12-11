package org.cardanofoundation.rosetta.api.mempool.service;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.openapitools.client.model.Operation;
import org.openapitools.client.model.Transaction;
import org.openapitools.client.model.TransactionIdentifier;
import org.springframework.beans.factory.annotation.Autowired;

import org.cardanofoundation.rosetta.api.BaseMapperSetup;
import org.cardanofoundation.rosetta.api.account.mapper.AddressUtxoEntityToUtxo;
import org.cardanofoundation.rosetta.api.account.model.domain.Amt;
import org.cardanofoundation.rosetta.api.account.model.entity.AddressUtxoEntity;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressUtxoRepository;
import org.cardanofoundation.rosetta.api.block.mapper.BlockMapper;
import org.cardanofoundation.rosetta.api.mempool.model.MempoolSnapshot;
import org.cardanofoundation.rosetta.common.exception.ApiException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.cardanofoundation.rosetta.api.mempool.service.MempoolTestTransactions.*;
import static org.cardanofoundation.rosetta.common.util.RosettaConstants.RosettaErrorType.TRANSACTION_NOT_FOUND;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MempoolServiceImplTest extends BaseMapperSetup {

  private static final String INDEXED_TX = "47f2a85b713bcf587bd46896da628fd80c268665d9b86050a6a8cf9030c5b8d3";
  private static final String UNKNOWN_TX = "aa".repeat(32);

  @Autowired
  private BlockMapper blockMapper;

  @Autowired
  private AddressUtxoEntityToUtxo addressUtxoEntityToUtxo;

  private final MempoolMonitor mempoolMonitor = mock(MempoolMonitor.class);
  private final AddressUtxoRepository addressUtxoRepository = mock(AddressUtxoRepository.class);

  private MempoolServiceImpl mempoolService;

  @BeforeEach
  void setUp() {
    mempoolService = new MempoolServiceImpl(mempoolMonitor, addressUtxoRepository, addressUtxoEntityToUtxo,
        tokenRegistryService, blockMapper);
    when(addressUtxoRepository.findByTxHashIn(anyList())).thenReturn(List.of());
  }

  private void mempoolHolds(byte[]... transactions) {
    when(mempoolMonitor.snapshot()).thenReturn(MempoolMonitor.toSnapshot(List.of(transactions), Instant.now()));
  }

  private static String hash(byte[] tx) {
    return MempoolTransactionDecoder.txHash(tx);
  }

  @Nested
  class Mempool {

    @Test
    void listsTheTransactionHashesInMempoolOrder() {
      byte[] first = transaction(List.of(input(INDEXED_TX, 0)), List.of(adaOutput(1_000_000)), 170_000, true);
      byte[] second = transaction(List.of(input(INDEXED_TX, 1)), List.of(adaOutput(2_000_000)), 170_000, true);
      mempoolHolds(first, second);

      assertThat(mempoolService.getCurrentTransactionIdentifiers()).extracting(TransactionIdentifier::getHash)
          .containsExactly(hash(first), hash(second));
    }

    @Test
    void isEmptyBeforeTheFirstPoll() {
      when(mempoolMonitor.snapshot()).thenReturn(MempoolSnapshot.EMPTY);

      assertThat(mempoolService.getCurrentTransactionIdentifiers()).isEmpty();
    }
  }

  @Nested
  class MempoolTransaction {

    @Test
    void aHashThatIsNotInTheMempoolIsNotFound() {
      mempoolHolds(transaction(List.of(input(INDEXED_TX, 0)), List.of(adaOutput(1_000_000)), 170_000, true));

      assertThatThrownBy(() -> mempoolService.getTransaction(UNKNOWN_TX))
          .isInstanceOf(ApiException.class)
          .satisfies(e -> assertThat(((ApiException) e).getError().getCode())
              .isEqualTo(TRANSACTION_NOT_FOUND.getCode()));
    }

    @Test
    void inputsAreResolvedFromTheIndexedOutputsAndOperationsHaveNoStatus() {
      byte[] tx = transaction(List.of(input(INDEXED_TX, 0)), List.of(adaOutput(4_830_000)), 170_000, true);
      mempoolHolds(tx);
      AddressUtxoEntity spent = indexedOutput(INDEXED_TX, 0, 5_000_000);
      when(addressUtxoRepository.findByTxHashIn(List.of(INDEXED_TX))).thenReturn(List.of(spent));

      Transaction transaction = mempoolService.getTransaction(hash(tx));

      assertThat(transaction.getTransactionIdentifier().getHash()).isEqualTo(hash(tx));
      assertThat(transaction.getOperations()).extracting(Operation::getType).containsExactly("input", "output");
      assertThat(transaction.getOperations()).extracting(Operation::getStatus).containsOnlyNulls();
      Operation input = transaction.getOperations().getFirst();
      assertThat(input.getAccount().getAddress()).isEqualTo(ADDRESS);
      assertThat(input.getAmount().getValue()).isEqualTo("-5000000");
      assertThat(input.getCoinChange().getCoinIdentifier().getIdentifier()).isEqualTo(INDEXED_TX + ":0");
      Operation output = transaction.getOperations().get(1);
      assertThat(output.getAccount().getAddress()).isEqualTo(ADDRESS);
      assertThat(output.getAmount().getValue()).isEqualTo("4830000");
    }

    @Test
    void anInputSpendingAnotherMempoolTransactionIsResolvedFromThatTransaction() {
      byte[] parent = transaction(List.of(input(INDEXED_TX, 0)), List.of(adaOutput(1_000_000), adaOutput(3_000_000)),
          170_000, true);
      byte[] child = transaction(List.of(input(hash(parent), 1)), List.of(adaOutput(2_830_000)), 170_000, true);
      mempoolHolds(parent, child);

      Transaction transaction = mempoolService.getTransaction(hash(child));

      Operation input = transaction.getOperations().getFirst();
      assertThat(input.getType()).isEqualTo("input");
      assertThat(input.getAccount().getAddress()).isEqualTo(ADDRESS);
      assertThat(input.getAmount().getValue()).isEqualTo("-3000000");
    }

    @Test
    void nativeAssetsOfOutputsAreReturnedAsTokenBundles() {
      byte[] tx = transaction(List.of(input(INDEXED_TX, 0)), List.of(tokenOutput(2_000_000, 42)), 170_000, true);
      mempoolHolds(tx);
      AddressUtxoEntity spent = indexedOutput(INDEXED_TX, 0, 2_170_000);
      when(addressUtxoRepository.findByTxHashIn(List.of(INDEXED_TX))).thenReturn(List.of(spent));

      Operation output = mempoolService.getTransaction(hash(tx)).getOperations().get(1);

      assertThat(output.getMetadata().getTokenBundle()).singleElement().satisfies(bundle -> {
        assertThat(bundle.getPolicyId()).isEqualTo(POLICY_ID);
        assertThat(bundle.getTokens()).singleElement().satisfies(token -> {
          assertThat(token.getCurrency().getSymbol()).isEqualTo(ASSET_NAME_HEX);
          assertThat(token.getValue()).isEqualTo("42");
        });
      });
    }
  }

  private static AddressUtxoEntity indexedOutput(String txHash, int index, long lovelace) {
    AddressUtxoEntity entity = mock(AddressUtxoEntity.class);
    when(entity.getTxHash()).thenReturn(txHash);
    when(entity.getOutputIndex()).thenReturn(index);
    when(entity.getOwnerAddr()).thenReturn(ADDRESS);
    when(entity.getAmounts()).thenReturn(List.of(Amt.builder().unit("lovelace").quantity(BigInteger.valueOf(lovelace)).build()));
    return entity;
  }

}
