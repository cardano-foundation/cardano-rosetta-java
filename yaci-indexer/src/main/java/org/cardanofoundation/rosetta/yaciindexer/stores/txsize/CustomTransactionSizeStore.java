package org.cardanofoundation.rosetta.yaciindexer.stores.txsize;

import java.util.List;
import java.util.Objects;

import javax.annotation.Nullable;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.bloxbean.cardano.yaci.helper.model.Transaction;
import com.bloxbean.cardano.yaci.store.events.RollbackEvent;
import com.bloxbean.cardano.yaci.store.events.TransactionEvent;
import com.bloxbean.cardano.yaci.store.transaction.util.TxSizeUtil;

import org.cardanofoundation.rosetta.yaciindexer.stores.txsize.model.TransactionSizeEntity;
import org.cardanofoundation.rosetta.yaciindexer.stores.txsize.model.TransactionSizeRepository;

import static com.bloxbean.cardano.client.util.HexUtil.decodeHexString;

@Service
@RequiredArgsConstructor
@Slf4j
public class CustomTransactionSizeStore {

  private final TransactionSizeRepository transactionSizeRepository;

  @EventListener
  @Transactional
  public void handleTransactionEvent(TransactionEvent transactionEvent) {
    try {
      List<TransactionSizeEntity> transactionSizeEntities = transactionEvent.getTransactions()
              .stream()
              .map(CustomTransactionSizeStore::convertToEntity)
              .filter(Objects::nonNull)
              .toList();

      transactionSizeRepository.saveAll(transactionSizeEntities);
    } catch (Exception e) {
      // DO NOT STOP PROCESSING IF ERROR OCCURRED
      log.error("Error while saving transaction size entities", e);

      // TODO add storing error to db?
    }
  }

  /**
   * Removes the sizes of the transactions rolled back, i.e. in blocks after the rollback point. Same listener pattern
   * as yaci-store's own stores ({@code @EventListener} + {@code @Transactional}): it joins the transaction that
   * publishes the event if there is one, and runs in its own transaction otherwise.
   */
  @EventListener
  @Transactional
  public void handleRollbackEvent(RollbackEvent rollbackEvent) {
    long rollbackSlot = rollbackEvent.getRollbackTo().getSlot();
    int deleted = transactionSizeRepository.deleteAfterSlot(rollbackSlot);
    log.info("Rollback to slot {}: removed {} transaction sizes", rollbackSlot, deleted);
  }

  /**
   * Removes sizes above the last stored block, at start-up and before yaci-store starts syncing (it starts on
   * {@code ApplicationReadyEvent}, which always follows {@code ApplicationStartedEvent}). Covers a rollback whose
   * yaci-store part was committed but whose {@link #handleRollbackEvent} did not run, e.g. the indexer stopped in
   * between: the table never keeps rows for blocks that are no longer stored.
   */
  @EventListener(ApplicationStartedEvent.class)
  @Transactional
  public void removeSizesAboveLastStoredBlock() {
    int deleted = transactionSizeRepository.deleteAboveLastStoredBlock();
    if (deleted > 0) {
      log.info("Removed {} transaction sizes above the last stored block (rollback not applied before a stop)", deleted);
    }
  }

  /**
   * Size from the original tx bytes (YaciConfig.returnFullTxCbor), so it matches the ledger / db-sync tx.size.
   */
  @Nullable
  private static TransactionSizeEntity convertToEntity(Transaction tx) {
    Integer size = tx.getTxCbor() == null ? null : TxSizeUtil.ledgerSize(decodeHexString(tx.getTxCbor()));
    if (size == null) {
      log.warn("No full CBOR for transaction {} in block {}, skipping its size", tx.getTxHash(), tx.getBlockNumber());
      return null;
    }

    return TransactionSizeEntity.builder()
            .txHash(tx.getTxHash())
            .size(size)
            .blockNumber(tx.getBlockNumber())
            .build();
  }

}
