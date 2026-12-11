package org.cardanofoundation.rosetta.yaciindexer.stores.balance;

import java.util.List;

import com.bloxbean.cardano.yaci.core.protocol.chainsync.messages.Point;
import com.bloxbean.cardano.yaci.store.events.EventMetadata;
import com.bloxbean.cardano.yaci.store.events.RollbackEvent;
import com.bloxbean.cardano.yaci.store.events.internal.CommitEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Watermark handling of the aggregate: applying committed ranges, rolling back, and healing a rollback that yaci-store
 * applied while this aggregate did not (the SQL itself runs against PostgreSQL and is verified on mainnet).
 */
@ExtendWith(MockitoExtension.class)
class AddressBalanceAggregateTest {

  private static final String STATE_SQL = "SELECT last_slot FROM rosetta_address_balance_state WHERE id = 1 FOR UPDATE";
  private static final String MAX_SURVIVING_SLOT_SQL = "SELECT MAX(slot) FROM block WHERE slot <= ?";

  @Mock private JdbcTemplate jdbc;
  @Mock private PlatformTransactionManager transactionManager;

  private AddressBalanceAggregate aggregate;

  @BeforeEach
  void setUp() {
    aggregate = new AddressBalanceAggregate(jdbc, transactionManager, 2160, 129_600);
    lenient().when(jdbc.update(argThat((String sql) -> sql != null), org.mockito.ArgumentMatchers.<Object>any()))
        .thenReturn(0);
  }

  @Nested
  @DisplayName("commit")
  class Commit {

    @Test
    void appliesTheRangeFromTheWatermarkWhenItsBlockIsStillStored() {
      when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of(1_000L));
      when(jdbc.queryForObject(MAX_SURVIVING_SLOT_SQL, Long.class, 1_000L)).thenReturn(1_000L);

      aggregate.handleCommit(commit(1_100L, 55L));

      verify(jdbc).update(argThat((String sql) -> sql.contains("INSERT INTO rosetta_address_balance_delta")),
          eq(1_000L), eq(1_100L), eq(1_000L), eq(1_100L));
      verify(jdbc, never()).update(argThat((String sql) -> sql.startsWith("DELETE FROM rosetta_address_balance_delta WHERE slot >")),
          anyLong());
    }

    @Test
    void healsAMissedRollbackBeforeApplyingTheRange() {
      // watermark 1,000 but the newest stored block at or below it is 900: yaci-store rolled back to 900
      when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of(1_000L), List.of(1_000L));
      when(jdbc.queryForObject(MAX_SURVIVING_SLOT_SQL, Long.class, 1_000L)).thenReturn(900L);

      aggregate.handleCommit(commit(1_050L, 52L));

      verify(jdbc).update(argThat((String sql) -> sql.startsWith("DELETE FROM rosetta_address_balance_delta WHERE slot >")),
          eq(900L));
      verify(jdbc).update(argThat((String sql) -> sql.contains("INSERT INTO rosetta_address_balance_delta")),
          eq(900L), eq(1_050L), eq(900L), eq(1_050L));
    }

    @Test
    void dropsTheStateWhenNoBlockIsStoredAtOrBelowTheWatermark() {
      when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of(1_000L));
      when(jdbc.queryForObject(MAX_SURVIVING_SLOT_SQL, Long.class, 1_000L)).thenReturn(null);

      aggregate.handleCommit(commit(1_100L, 55L));

      verify(jdbc).update("DELETE FROM rosetta_address_balance_state");
      verify(jdbc, never()).update(argThat((String sql) -> sql.contains("INSERT INTO rosetta_address_balance_delta")),
          anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void doesNothingBeforeTheBootstrap() {
      when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of());

      aggregate.handleCommit(commit(1_100L, 55L));

      verify(jdbc, never()).queryForObject(eq(MAX_SURVIVING_SLOT_SQL), eq(Long.class), anyLong());
    }
  }

  @Nested
  @DisplayName("rollback")
  class Rollback {

    @Test
    void reversesTheJournalAboveTheRollbackSlot() {
      when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of(1_000L));

      aggregate.handleRollback(RollbackEvent.builder().rollbackTo(new Point(950L, "hash")).build());

      verify(jdbc).update(argThat((String sql) -> sql.contains("INSERT INTO rosetta_address_balance")
          && sql.contains("? * sum(delta)")), eq(-1), eq(950L), eq(1_000L));
      verify(jdbc).update(argThat((String sql) -> sql.startsWith("DELETE FROM rosetta_address_balance_delta WHERE slot >")),
          eq(950L));
    }

    @Test
    void ignoresARollbackAboveTheWatermark() {
      when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of(1_000L));

      aggregate.handleRollback(RollbackEvent.builder().rollbackTo(new Point(1_200L, "hash")).build());

      verify(jdbc, never()).update(argThat((String sql) -> sql.startsWith("DELETE FROM rosetta_address_balance_delta WHERE slot >")),
          anyLong());
    }
  }

  private static CommitEvent<?> commit(long slot, long block) {
    return CommitEvent.builder().metadata(EventMetadata.builder().slot(slot).block(block).build()).build();
  }

}
