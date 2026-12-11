package org.cardanofoundation.rosetta.yaciindexer.stores.txsize;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.bloxbean.cardano.yaci.core.protocol.chainsync.messages.Point;
import com.bloxbean.cardano.yaci.store.events.RollbackEvent;
import com.bloxbean.cardano.yaci.store.events.TransactionEvent;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.cardanofoundation.rosetta.yaciindexer.TestDataGenerator;
import org.cardanofoundation.rosetta.yaciindexer.stores.txsize.model.TransactionSizeEntity;
import org.cardanofoundation.rosetta.yaciindexer.stores.txsize.model.TransactionSizeRepository;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class CustomTransactionSizeStoreTest {

  private CustomTransactionSizeStore customTransactionSizeStore;

  @Mock
  private TransactionSizeRepository transactionSizeRepository;

  @Captor
  private ArgumentCaptor<List<TransactionSizeEntity>> captor;

  @BeforeEach
  void setup() {
    customTransactionSizeStore = new CustomTransactionSizeStore(transactionSizeRepository);
  }

  @Test
  void givenFullTxCbor_shouldStoreLedgerSize() {
    TransactionEvent transactionEvent = TestDataGenerator.newTransactionEvent();

    customTransactionSizeStore.handleTransactionEvent(transactionEvent);

    Mockito.verify(transactionSizeRepository).saveAll(captor.capture());
    // size: 19-byte Alonzo+ tx CBOR minus the is_valid byte
    assertThat(captor.getValue())
            .containsExactlyInAnyOrder(
                    new TransactionSizeEntity("txHash1", 70001L, 18),
                    new TransactionSizeEntity("txHash2", 70002L, 18),
                    new TransactionSizeEntity("txHash3", 70003L, 18)
            );
  }

  @Test
  void givenNoFullTxCbor_shouldSkipThatTransaction() {
    TransactionEvent transactionEvent = TestDataGenerator.newTransactionEvent();
    transactionEvent.getTransactions().get(1).setTxCbor(null);

    customTransactionSizeStore.handleTransactionEvent(transactionEvent);

    Mockito.verify(transactionSizeRepository).saveAll(captor.capture());
    assertThat(captor.getValue())
            .extracting(TransactionSizeEntity::getTxHash)
            .containsExactlyInAnyOrder("txHash1", "txHash3");
  }

  @Test
  void givenIssue574Tx_shouldStoreLedgerSize() throws IOException {
    // preprod tx 9dd61bc7... (#574): 704 bytes on the wire, db-sync tx.size = 703
    TransactionEvent transactionEvent = TestDataGenerator.newTransactionEvent();
    try (InputStream in = getClass().getClassLoader().getResourceAsStream("tx-cbor/preprod-9dd61bc7.hex")) {
      assertThat(in).isNotNull();
      transactionEvent.getTransactions().get(0)
              .setTxCbor(new String(in.readAllBytes(), StandardCharsets.UTF_8).trim());
    }

    customTransactionSizeStore.handleTransactionEvent(transactionEvent);

    Mockito.verify(transactionSizeRepository).saveAll(captor.capture());
    assertThat(captor.getValue())
            .filteredOn(entity -> entity.getTxHash().equals("txHash1"))
            .extracting(TransactionSizeEntity::getSize)
            .containsExactly(703);
  }


  @Test
  void rollback_shouldDeleteTheSizesAfterTheRollbackSlot() {
    RollbackEvent rollbackEvent = RollbackEvent.builder().rollbackTo(new Point(205_000_000L, "blockhash")).build();
    Mockito.when(transactionSizeRepository.deleteAfterSlot(205_000_000L)).thenReturn(3);

    customTransactionSizeStore.handleRollbackEvent(rollbackEvent);

    Mockito.verify(transactionSizeRepository).deleteAfterSlot(205_000_000L);
  }


  @Test
  void startup_shouldRemoveSizesAboveTheLastStoredBlock() {
    Mockito.when(transactionSizeRepository.deleteAboveLastStoredBlock()).thenReturn(2);

    customTransactionSizeStore.removeSizesAboveLastStoredBlock();

    Mockito.verify(transactionSizeRepository).deleteAboveLastStoredBlock();
  }

}
