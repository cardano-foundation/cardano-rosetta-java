package org.cardanofoundation.rosetta.yaciindexer.stores.addresstx;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import com.bloxbean.cardano.yaci.store.events.RollbackEvent;
import com.bloxbean.cardano.yaci.store.events.internal.CommitEvent;

/**
 * Rosetta-owned address → transaction index ({@code rosetta_address_tx}) for {@code /search/transactions} by address.
 *
 * <p>For each committed slot range {@code (last_slot, commit slot]} it records, in SQL, the transactions in which an
 * address (payment address or stake address) received an output ({@code address_utxo}) or had one spent
 * ({@code tx_input ⋈ address_utxo}): the same two sources the current history queries read. Rows are not removed
 * when yaci-store prunes the spent outputs, so the history after the bootstrap stays complete.</p>
 *
 * <p>Same safety as the balance aggregate: runs after yaci-store's commit in its own transaction, progress is a
 * watermark, rollback deletes the rows above the rollback slot.</p>
 */
@Slf4j
@Service
@Profile("!h2 & !h2-testdata & !test-integration")
@ConditionalOnProperty(name = "rosetta.address-tx-index.enabled", havingValue = "true")
public class AddressTxIndex {

  /** Below any slot yaci-store writes (genesis outputs included). */
  private static final long BEFORE_GENESIS_SLOT = Long.MIN_VALUE;

  private static final String STATE_SQL = "SELECT last_slot FROM rosetta_address_tx_state WHERE id = 1 FOR UPDATE";

  /** Index rows of outputs with slot in (?, ?] and of spends with spent_at_slot in (?, ?]. */
  private static final String INSERT_RANGE_SQL = """
      INSERT INTO rosetta_address_tx (address, slot, tx_hash)
      SELECT address, slot, tx_hash FROM (
          SELECT u.owner_addr AS address, u.slot, u.tx_hash FROM address_utxo u
          WHERE u.slot > ? AND u.slot <= ?
          UNION ALL
          SELECT u.owner_stake_addr, u.slot, u.tx_hash FROM address_utxo u
          WHERE u.slot > ? AND u.slot <= ? AND u.owner_stake_addr IS NOT NULL
          UNION ALL
          SELECT u.owner_addr, i.spent_at_slot, i.spent_tx_hash
          FROM tx_input i JOIN address_utxo u ON u.tx_hash = i.tx_hash AND u.output_index = i.output_index
          WHERE i.spent_at_slot > ? AND i.spent_at_slot <= ?
          UNION ALL
          SELECT u.owner_stake_addr, i.spent_at_slot, i.spent_tx_hash
          FROM tx_input i JOIN address_utxo u ON u.tx_hash = i.tx_hash AND u.output_index = i.output_index
          WHERE i.spent_at_slot > ? AND i.spent_at_slot <= ? AND u.owner_stake_addr IS NOT NULL
      ) r
      WHERE address IS NOT NULL AND tx_hash IS NOT NULL
      ON CONFLICT DO NOTHING
      """;

  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final int snapshotDepthBlocks;
  private final AtomicBoolean bootstrapping = new AtomicBoolean(false);

  public AddressTxIndex(JdbcTemplate jdbc,
                        PlatformTransactionManager transactionManager,
                        @Value("${rosetta.address-tx-index.snapshot-depth-blocks:2160}") int snapshotDepthBlocks) {
    this.jdbc = jdbc;
    this.tx = new TransactionTemplate(transactionManager);
    this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.snapshotDepthBlocks = snapshotDepthBlocks;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void handleCommit(CommitEvent<?> commitEvent) {
    long toSlot = commitEvent.getMetadata().getSlot();
    try {
      tx.executeWithoutResult(status -> {
        List<Long> state = jdbc.queryForList(STATE_SQL, Long.class);
        if (state.isEmpty()) {
          return;
        }
        Long fromSlot = healMissedRollback(state.getFirst());
        if (fromSlot == null || toSlot <= fromSlot) {
          return;
        }
        insertRange(fromSlot, toSlot);
      });
    } catch (RuntimeException e) {
      log.error("Address tx index: could not index up to slot {}, will retry on the next commit", toSlot, e);
    }
  }

  /**
   * Same listener pattern as yaci-store's own stores ({@code @EventListener} + {@code @Transactional}): joins the
   * transaction publishing the event if there is one, runs in its own otherwise. A rollback that is missed anyway
   * (the indexer stopped in between) is healed on the next commit, see {@link #healMissedRollback}.
   */
  @EventListener
  @Transactional
  public void handleRollback(RollbackEvent rollbackEvent) {
    List<Long> state = jdbc.queryForList(STATE_SQL, Long.class);
    if (!state.isEmpty() && state.getFirst() > rollbackEvent.getRollbackTo().getSlot()) {
      rollbackTo(rollbackEvent.getRollbackTo().getSlot());
    }
  }

  private void rollbackTo(long rollbackSlot) {
    int removed = jdbc.update("DELETE FROM rosetta_address_tx WHERE slot > ?", rollbackSlot);
    jdbc.update("UPDATE rosetta_address_tx_state SET last_slot = ?, updated_at = now() WHERE id = 1", rollbackSlot);
    log.info("Address tx index: rolled back to slot {}, {} rows removed", rollbackSlot, removed);
  }

  /**
   * The watermark is always the slot of a stored block. If that block is gone, yaci-store rolled it back while
   * {@link #handleRollback} did not run: roll the index back to the newest block still stored first. Returns the slot
   * to continue from, or null when no block is stored at or below the watermark (the state is dropped and the
   * scheduled bootstrap starts over).
   */
  @Nullable
  private Long healMissedRollback(long watermarkSlot) {
    Long surviving = jdbc.queryForObject("SELECT MAX(slot) FROM block WHERE slot <= ?", Long.class, watermarkSlot);
    if (surviving != null && surviving == watermarkSlot) {
      return watermarkSlot;
    }
    if (surviving == null) {
      log.warn("Address tx index: no block stored at or below watermark slot {}, bootstrapping again", watermarkSlot);
      jdbc.update("DELETE FROM rosetta_address_tx_state");
      return null;
    }
    log.warn("Address tx index: block at watermark slot {} is no longer stored, rolling back to slot {}",
        watermarkSlot, surviving);
    rollbackTo(surviving);

    return surviving;
  }

  private int insertRange(long fromSlot, long toSlot) {
    int rows = jdbc.update(INSERT_RANGE_SQL,
        fromSlot, toSlot, fromSlot, toSlot, fromSlot, toSlot, fromSlot, toSlot);
    jdbc.update("UPDATE rosetta_address_tx_state SET last_slot = ?, updated_at = now() WHERE id = 1", toSlot);
    return rows;
  }

  /**
   * Indexes everything address_utxo/tx_input hold up to a block {@code snapshot-depth-blocks} below the tip, once.
   * That is exactly what the current history queries see, so the index starts with the same answers.
   */
  @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
  public void bootstrapIfNeeded() {
    if (!bootstrapping.compareAndSet(false, true)) {
      return;
    }
    try {
      Integer states = jdbc.queryForObject("SELECT count(*) FROM rosetta_address_tx_state", Integer.class);
      if (states != null && states > 0) {
        return;
      }
      tx.executeWithoutResult(status -> {
        Long slot = jdbc.queryForObject(
            "SELECT slot FROM block WHERE number = (SELECT max(number) FROM block) - ?", Long.class, snapshotDepthBlocks);
        log.info("Address tx index: bootstrapping up to slot {}", slot);
        long started = System.currentTimeMillis();
        jdbc.update("TRUNCATE rosetta_address_tx");
        jdbc.update("INSERT INTO rosetta_address_tx_state (id, last_slot, updated_at) VALUES (1, ?, now())",
            BEFORE_GENESIS_SLOT);
        int rows = insertRange(BEFORE_GENESIS_SLOT, slot);
        log.info("Address tx index: {} rows indexed in {} s", rows, (System.currentTimeMillis() - started) / 1000);
      });
    } catch (RuntimeException e) {
      log.error("Address tx index: bootstrap failed, will retry", e);
    } finally {
      bootstrapping.set(false);
    }
  }

}
