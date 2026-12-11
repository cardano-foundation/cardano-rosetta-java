package org.cardanofoundation.rosetta.yaciindexer.stores.balance;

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
 * Rosetta-owned current balance per (address, unit): {@code rosetta_address_balance}, plus a journal of the
 * per-slot changes ({@code rosetta_address_balance_delta}) for the pruning grace window.
 *
 * <p>Nothing is read from the event payloads (yaci-store's {@code AddressUtxoEvent} carries inputs only as
 * references). After each commit the changes of the committed slot range {@code (last_slot, commit slot]} are
 * computed in SQL from {@code address_utxo} (outputs) and {@code tx_input ⋈ address_utxo} (spent outputs, still
 * present because pruning keeps them for the grace window). The range comes from the stored watermark, so a
 * batch that is delivered again cannot be counted twice.</p>
 *
 * <p>The handlers run after yaci-store's transaction has committed, in their own transaction: an error here
 * cannot fail a block commit. The watermark then stays where it was and the next commit retries the range.</p>
 *
 * <p>Bootstrap: one {@code INSERT … SELECT} of the unspent outputs at a block {@code snapshot-depth-blocks} below the
 * tip, a block no rollback can reach. No replay from genesis is needed.</p>
 */
@Slf4j
@Service
@Profile("!h2 & !h2-testdata & !test-integration")
@ConditionalOnProperty(name = "rosetta.balance-aggregate.enabled", havingValue = "true")
public class AddressBalanceAggregate {

  private static final String STATE_SQL =
      "SELECT last_slot FROM rosetta_address_balance_state WHERE id = 1 FOR UPDATE";

  /** Net change per (address, unit, slot) of the outputs created and spent in the slot range (?, ?]. */
  private static final String INSERT_DELTAS_SQL = """
      INSERT INTO rosetta_address_balance_delta (address, unit, slot, block, delta)
      SELECT address, unit, slot, max(block), sum(q)
      FROM (
          SELECT u.owner_addr AS address, a->>'unit' AS unit, u.slot, u.block, (a->>'quantity')::numeric AS q
          FROM address_utxo u CROSS JOIN LATERAL jsonb_array_elements(u.amounts) a
          WHERE u.slot > ? AND u.slot <= ?
          UNION ALL
          SELECT u.owner_addr, a->>'unit', i.spent_at_slot, i.spent_at_block, -(a->>'quantity')::numeric
          FROM tx_input i
          JOIN address_utxo u ON u.tx_hash = i.tx_hash AND u.output_index = i.output_index
          CROSS JOIN LATERAL jsonb_array_elements(u.amounts) a
          WHERE i.spent_at_slot > ? AND i.spent_at_slot <= ?
      ) d
      WHERE address IS NOT NULL
      GROUP BY address, unit, slot
      HAVING sum(q) <> 0
      """;

  /** Adds the journal rows of the slot range (?, ?] to the balances, with the given sign. */
  private static final String APPLY_DELTAS_SQL = """
      INSERT INTO rosetta_address_balance (address, unit, quantity)
      SELECT address, unit, ? * sum(delta)
      FROM rosetta_address_balance_delta
      WHERE slot > ? AND slot <= ?
      GROUP BY address, unit
      ON CONFLICT (address, unit) DO UPDATE SET quantity = rosetta_address_balance.quantity + EXCLUDED.quantity
      """;

  private static final String DELETE_ZERO_BALANCES_SQL = """
      DELETE FROM rosetta_address_balance b
      USING (SELECT DISTINCT address, unit FROM rosetta_address_balance_delta WHERE slot > ? AND slot <= ?) t
      WHERE b.address = t.address AND b.unit = t.unit AND b.quantity = 0
      """;

  private static final String BOOTSTRAP_SQL = """
      INSERT INTO rosetta_address_balance (address, unit, quantity)
      SELECT u.owner_addr, a->>'unit', sum((a->>'quantity')::numeric)
      FROM address_utxo u CROSS JOIN LATERAL jsonb_array_elements(u.amounts) a
      WHERE u.slot <= ? AND u.owner_addr IS NOT NULL
        AND NOT EXISTS (SELECT 1 FROM tx_input i
                        WHERE i.tx_hash = u.tx_hash AND i.output_index = u.output_index AND i.spent_at_slot <= ?)
      GROUP BY u.owner_addr, a->>'unit'
      HAVING sum((a->>'quantity')::numeric) <> 0
      """;

  /** Outputs created in the slot range (?, ?], for /account/coins. */
  private static final String INSERT_UNSPENT_SQL = """
      INSERT INTO rosetta_utxo_unspent (owner_addr, tx_hash, output_index, slot, amounts)
      SELECT owner_addr, tx_hash, output_index, slot, amounts FROM address_utxo
      WHERE slot > ? AND slot <= ? AND owner_addr IS NOT NULL AND amounts IS NOT NULL
      ON CONFLICT DO NOTHING
      """;

  /** Records the outputs spent in the slot range (?, ?], so a rollback can restore them. */
  private static final String JOURNAL_SPENT_SQL = """
      INSERT INTO rosetta_utxo_spent_journal (tx_hash, output_index, spent_slot)
      SELECT tx_hash, output_index, spent_at_slot FROM tx_input
      WHERE spent_at_slot > ? AND spent_at_slot <= ?
      ON CONFLICT DO NOTHING
      """;

  /** Removes the outputs spent in the slot range (?, ?]. */
  private static final String DELETE_SPENT_SQL = """
      DELETE FROM rosetta_utxo_unspent u USING tx_input i
      WHERE i.spent_at_slot > ? AND i.spent_at_slot <= ?
        AND u.tx_hash = i.tx_hash AND u.output_index = i.output_index
      """;

  /** Puts back the outputs spent after slot ? that were created at or before it (address_utxo still has them). */
  private static final String RESTORE_SPENT_SQL = """
      INSERT INTO rosetta_utxo_unspent (owner_addr, tx_hash, output_index, slot, amounts)
      SELECT u.owner_addr, u.tx_hash, u.output_index, u.slot, u.amounts
      FROM rosetta_utxo_spent_journal j
      JOIN address_utxo u ON u.tx_hash = j.tx_hash AND u.output_index = j.output_index
      WHERE j.spent_slot > ? AND u.slot <= ? AND u.owner_addr IS NOT NULL AND u.amounts IS NOT NULL
      ON CONFLICT DO NOTHING
      """;

  private static final String BOOTSTRAP_UNSPENT_SQL = """
      INSERT INTO rosetta_utxo_unspent (owner_addr, tx_hash, output_index, slot, amounts)
      SELECT u.owner_addr, u.tx_hash, u.output_index, u.slot, u.amounts
      FROM address_utxo u
      WHERE u.slot <= ? AND u.owner_addr IS NOT NULL AND u.amounts IS NOT NULL
        AND NOT EXISTS (SELECT 1 FROM tx_input i
                        WHERE i.tx_hash = u.tx_hash AND i.output_index = u.output_index AND i.spent_at_slot <= ?)
      """;

  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final int snapshotDepthBlocks;
  private final int journalBlocks;
  private final AtomicBoolean bootstrapping = new AtomicBoolean(false);

  public AddressBalanceAggregate(JdbcTemplate jdbc,
                                 PlatformTransactionManager transactionManager,
                                 @Value("${rosetta.balance-aggregate.snapshot-depth-blocks:2160}") int snapshotDepthBlocks,
                                 @Value("${rosetta.balance-aggregate.journal-blocks:129600}") int journalBlocks) {
    this.jdbc = jdbc;
    this.tx = new TransactionTemplate(transactionManager);
    this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.snapshotDepthBlocks = snapshotDepthBlocks;
    this.journalBlocks = journalBlocks;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void handleCommit(CommitEvent<?> commitEvent) {
    long toSlot = commitEvent.getMetadata().getSlot();
    long toBlock = commitEvent.getMetadata().getBlock();
    try {
      tx.executeWithoutResult(status -> applyUpTo(toSlot, toBlock));
    } catch (RuntimeException e) {
      log.error("Address balance aggregate: could not apply changes up to slot {}, will retry on the next commit",
          toSlot, e);
    }
  }

  /**
   * Same listener pattern as yaci-store's own stores ({@code @EventListener} + {@code @Transactional}): joins the
   * transaction publishing the event if there is one, runs in its own otherwise. A rollback that is missed anyway
   * (the indexer stopped between yaci-store's rollback and this one) is healed on the next commit, see
   * {@link #healMissedRollback}.
   */
  @EventListener
  @Transactional
  public void handleRollback(RollbackEvent rollbackEvent) {
    rollbackTo(rollbackEvent.getRollbackTo().getSlot());
  }

  private void applyUpTo(long toSlot, long toBlock) {
    List<Long> state = jdbc.queryForList(STATE_SQL, Long.class);
    if (state.isEmpty()) {
      return; // not bootstrapped yet
    }
    Long fromSlot = healMissedRollback(state.getFirst());
    if (fromSlot == null || toSlot <= fromSlot) {
      return; // nothing stored below the watermark any more: bootstrap again
    }
    int deltas = jdbc.update(INSERT_DELTAS_SQL, fromSlot, toSlot, fromSlot, toSlot);
    jdbc.update(APPLY_DELTAS_SQL, 1, fromSlot, toSlot);
    jdbc.update(DELETE_ZERO_BALANCES_SQL, fromSlot, toSlot);
    jdbc.update(INSERT_UNSPENT_SQL, fromSlot, toSlot);
    jdbc.update(JOURNAL_SPENT_SQL, fromSlot, toSlot);
    jdbc.update(DELETE_SPENT_SQL, fromSlot, toSlot);
    jdbc.update("UPDATE rosetta_address_balance_state SET last_slot = ?, last_block = ?, updated_at = now() WHERE id = 1",
        toSlot, toBlock);
    log.debug("Address balance aggregate: slots ({}, {}] applied, {} delta rows", fromSlot, toSlot, deltas);
  }

  /**
   * The watermark is always the slot of a stored block. If that block is gone, yaci-store rolled it back while
   * {@link #handleRollback} did not run (e.g. the indexer stopped in between): roll the aggregate back to the newest
   * block still stored before applying anything new. Returns the slot to continue from, or null when no block is
   * stored at or below the watermark any more: then the state is dropped and the scheduled bootstrap starts over.
   */
  @Nullable
  private Long healMissedRollback(long watermarkSlot) {
    Long surviving = jdbc.queryForObject("SELECT MAX(slot) FROM block WHERE slot <= ?", Long.class, watermarkSlot);
    if (surviving != null && surviving == watermarkSlot) {
      return watermarkSlot;
    }
    if (surviving == null) {
      log.warn("Address balance aggregate: no block stored at or below watermark slot {}, bootstrapping again",
          watermarkSlot);
      jdbc.update("DELETE FROM rosetta_address_balance_state");
      return null;
    }
    log.warn("Address balance aggregate: block at watermark slot {} is no longer stored, rolling back to slot {}",
        watermarkSlot, surviving);
    rollbackTo(surviving);

    return surviving;
  }

  private void rollbackTo(long rollbackSlot) {
    List<Long> state = jdbc.queryForList(STATE_SQL, Long.class);
    if (state.isEmpty() || state.getFirst() <= rollbackSlot) {
      return;
    }
    long lastSlot = state.getFirst();
    jdbc.update(APPLY_DELTAS_SQL, -1, rollbackSlot, lastSlot);
    jdbc.update(DELETE_ZERO_BALANCES_SQL, rollbackSlot, lastSlot);
    int removed = jdbc.update("DELETE FROM rosetta_address_balance_delta WHERE slot > ?", rollbackSlot);
    jdbc.update("DELETE FROM rosetta_utxo_unspent WHERE slot > ?", rollbackSlot);
    jdbc.update(RESTORE_SPENT_SQL, rollbackSlot, rollbackSlot);
    jdbc.update("DELETE FROM rosetta_utxo_spent_journal WHERE spent_slot > ?", rollbackSlot);
    jdbc.update("""
        UPDATE rosetta_address_balance_state
        SET last_slot = ?, last_block = (SELECT max(number) FROM block WHERE slot <= ?), updated_at = now()
        WHERE id = 1
        """, rollbackSlot, rollbackSlot);
    log.info("Address balance aggregate: rolled back from slot {} to {}, {} delta rows reversed",
        lastSlot, rollbackSlot, removed);
  }

  /** Takes the snapshot once, when there is no state row yet. Runs beside the sync, which it does not block. */
  @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
  public void bootstrapIfNeeded() {
    if (!bootstrapping.compareAndSet(false, true)) {
      return;
    }
    try {
      Integer states = jdbc.queryForObject("SELECT count(*) FROM rosetta_address_balance_state", Integer.class);
      if (states != null && states > 0) {
        return;
      }
      tx.executeWithoutResult(status -> bootstrap());
    } catch (RuntimeException e) {
      log.error("Address balance aggregate: bootstrap failed, will retry", e);
    } finally {
      bootstrapping.set(false);
    }
  }

  private void bootstrap() {
    var snapshot = jdbc.queryForMap("""
        SELECT number, slot FROM block
        WHERE number = (SELECT max(number) FROM block) - ?
        """, snapshotDepthBlocks);
    long block = ((Number) snapshot.get("number")).longValue();
    long slot = ((Number) snapshot.get("slot")).longValue();
    log.info("Address balance aggregate: taking the snapshot at block {} (slot {})", block, slot);
    long started = System.currentTimeMillis();
    jdbc.update("TRUNCATE rosetta_address_balance, rosetta_address_balance_delta, "
        + "rosetta_utxo_unspent, rosetta_utxo_spent_journal");
    int rows = jdbc.update(BOOTSTRAP_SQL, slot, slot);
    int unspent = jdbc.update(BOOTSTRAP_UNSPENT_SQL, slot, slot);
    jdbc.update("""
        INSERT INTO rosetta_address_balance_state (id, last_slot, last_block, journal_from_slot, journal_from_block, updated_at)
        VALUES (1, ?, ?, ?, ?, now())
        """, slot, block, slot, block);
    log.info("Address balance aggregate: snapshot of {} (address, unit) balances and {} unspent outputs taken in {} s",
        rows, unspent, (System.currentTimeMillis() - started) / 1000);
  }

  /** Drops the journal rows older than {@code journal-blocks}: a balance is only derived where Rosetta serves one. */
  @Scheduled(initialDelay = 600_000, fixedDelay = 3_600_000)
  public void pruneJournal() {
    try {
      tx.executeWithoutResult(status -> {
        List<Long> state = jdbc.queryForList(STATE_SQL, Long.class);
        if (state.isEmpty()) {
          return;
        }
        var cutoff = jdbc.queryForList("""
            SELECT number, slot FROM block WHERE number = (SELECT max(number) FROM block) - ?
            """, journalBlocks);
        if (cutoff.isEmpty()) {
          return;
        }
        long block = ((Number) cutoff.getFirst().get("number")).longValue();
        long slot = ((Number) cutoff.getFirst().get("slot")).longValue();
        int removed = jdbc.update("DELETE FROM rosetta_address_balance_delta WHERE slot <= ?", slot);
        jdbc.update("""
            DELETE FROM rosetta_utxo_spent_journal
            WHERE spent_slot <= (SELECT slot FROM block WHERE number = (SELECT max(number) FROM block) - ?)
            """, snapshotDepthBlocks);
        jdbc.update("""
            UPDATE rosetta_address_balance_state SET journal_from_slot = ?, journal_from_block = ?
            WHERE id = 1 AND journal_from_slot < ?
            """, slot, block, slot);
        log.info("Address balance aggregate: {} journal rows up to slot {} removed", removed, slot);
      });
    } catch (RuntimeException e) {
      log.error("Address balance aggregate: journal pruning failed", e);
    }
  }

}
