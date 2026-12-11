package org.cardanofoundation.rosetta.yaciindexer.stores.txsize;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.bloxbean.cardano.yaci.store.common.service.CursorService;
import com.bloxbean.cardano.yaci.store.events.EpochChangeEvent;

import org.cardanofoundation.rosetta.yaciindexer.stores.txsize.model.TransactionSizeRepository;

/**
 * Prunes {@code transaction_size} together with yaci-store's spent-UTxO pruning ({@code REMOVE_SPENT_UTXOS}): the
 * same switch, grace window and schedule as yaci-store's {@code UtxoPruningService}, so both cut at the same block.
 *
 * <p>Every size older than the grace window is removed (by age, there is no "spent" here). The API then reports
 * size 0 for those transactions ("0 when the size is not available"), as it already returns their inputs without
 * address and amount once the spent outputs are pruned; {@code oldest_block_identifier} marks the boundary.</p>
 *
 * <p>Deletes walk block ranges from the oldest stored block up to the cutoff, each range in its own transaction, so
 * locks stay short. Rollbacks delete at the other end of the table (newest blocks), so the two never overlap.</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(value = "store.utxo.pruning-enabled", havingValue = "true")
public class TransactionSizePruningService {

  /** About 3,200 rows per delete on mainnet (about 6.4 transactions per block). */
  static final long BLOCKS_PER_DELETE = 500;

  private final TransactionSizeRepository transactionSizeRepository;
  private final CursorService cursorService;
  private final TransactionTemplate transactionTemplate;
  private final long safeBlocks;

  private final AtomicBoolean pruning = new AtomicBoolean(false);

  public TransactionSizePruningService(TransactionSizeRepository transactionSizeRepository,
                                       CursorService cursorService,
                                       TransactionTemplate transactionTemplate,
                                       @Value("${store.utxo.pruning-safe-blocks:2160}") long safeBlocks) {
    this.transactionSizeRepository = transactionSizeRepository;
    this.cursorService = cursorService;
    this.transactionTemplate = transactionTemplate;
    this.safeBlocks = safeBlocks;
  }

  @Scheduled(fixedRateString = "${store.utxo.pruning-interval:86400}", timeUnit = TimeUnit.SECONDS, initialDelay = 120)
  public void onSchedule() {
    Thread.startVirtualThread(this::prune);
  }

  @EventListener
  public void onEpochChange(EpochChangeEvent epochChangeEvent) {
    Thread.startVirtualThread(this::prune);
  }

  /** Deletes the sizes below the cutoff; returns the number of rows deleted (0 when another run is in progress). */
  long prune() {
    if (!pruning.compareAndSet(false, true)) {
      log.info("Transaction size pruning is already in progress, skipping this run");
      return 0;
    }
    try {
      return cursorService.getCursor()
          .map(cursor -> pruneBelow(cursor.getBlock() - safeBlocks))
          .orElse(0L);
    } finally {
      pruning.set(false);
    }
  }

  private long pruneBelow(long cutoff) {
    if (cutoff <= 0) {
      return 0;
    }
    Long oldest = transactionSizeRepository.findOldestBlockNumber();
    if (oldest == null || oldest >= cutoff) {
      return 0;
    }

    long t1 = System.currentTimeMillis();
    long deleted = 0;
    for (long from = oldest; from < cutoff; from += BLOCKS_PER_DELETE) {
      long rangeFrom = from;
      long rangeTo = Math.min(from + BLOCKS_PER_DELETE, cutoff);
      Integer count = transactionTemplate.execute(status ->
          transactionSizeRepository.deleteBlockRange(rangeFrom, rangeTo));
      deleted += count == null ? 0 : count;
    }
    log.info("Deleted {} transaction sizes before block {}, time taken: {} ms", deleted, cutoff,
        System.currentTimeMillis() - t1);

    return deleted;
  }

}
