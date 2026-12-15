package org.cardanofoundation.rosetta.yaciindexer.stores.addresstx;

import java.util.List;

import com.bloxbean.cardano.yaci.core.protocol.chainsync.messages.Point;
import com.bloxbean.cardano.yaci.store.events.EventMetadata;
import com.bloxbean.cardano.yaci.store.events.RollbackEvent;
import com.bloxbean.cardano.yaci.store.events.internal.CommitEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Watermark handling of the index: rollback and healing a rollback that yaci-store applied while this index did not. */
@ExtendWith(MockitoExtension.class)
class AddressTxIndexTest {

  private static final String STATE_SQL = "SELECT last_slot FROM rosetta_address_tx_state WHERE id = 1 FOR UPDATE";
  private static final String MAX_SURVIVING_SLOT_SQL = "SELECT MAX(slot) FROM block WHERE slot <= ?";
  private static final String DELETE_ROWS_SQL = "DELETE FROM rosetta_address_tx WHERE slot > ?";

  @Mock private JdbcTemplate jdbc;
  @Mock private PlatformTransactionManager transactionManager;

  private AddressTxIndex index;

  @BeforeEach
  void setUp() {
    index = new AddressTxIndex(jdbc, transactionManager, 2160);
  }

  @Test
  void rollbackRemovesTheRowsAboveTheRollbackSlot() {
    when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of(1_000L));

    index.handleRollback(RollbackEvent.builder().rollbackTo(new Point(950L, "hash")).build());

    verify(jdbc).update(DELETE_ROWS_SQL, 950L);
  }

  @Test
  void rollbackAboveTheWatermarkChangesNothing() {
    when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of(1_000L));

    index.handleRollback(RollbackEvent.builder().rollbackTo(new Point(1_200L, "hash")).build());

    verify(jdbc, never()).update(eq(DELETE_ROWS_SQL), anyLong());
  }

  @Test
  void aCommitHealsAMissedRollbackBeforeIndexingTheRange() {
    when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of(1_000L));
    when(jdbc.queryForObject(MAX_SURVIVING_SLOT_SQL, Long.class, 1_000L)).thenReturn(900L);

    index.handleCommit(commit(1_050L));

    verify(jdbc).update(DELETE_ROWS_SQL, 900L);
    verify(jdbc).update(argThat((String sql) -> sql != null && sql.contains("INSERT INTO rosetta_address_tx")),
        eq(900L), eq(1_050L), eq(900L), eq(1_050L), eq(900L), eq(1_050L), eq(900L), eq(1_050L));
  }

  @Test
  void aCommitWithAStoredWatermarkBlockOnlyIndexesTheRange() {
    when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of(1_000L));
    when(jdbc.queryForObject(MAX_SURVIVING_SLOT_SQL, Long.class, 1_000L)).thenReturn(1_000L);

    index.handleCommit(commit(1_100L));

    verify(jdbc, never()).update(eq(DELETE_ROWS_SQL), anyLong());
  }

  @Test
  void noStoredBlockLeftDropsTheStateForANewBootstrap() {
    when(jdbc.queryForList(STATE_SQL, Long.class)).thenReturn(List.of(1_000L));
    when(jdbc.queryForObject(MAX_SURVIVING_SLOT_SQL, Long.class, 1_000L)).thenReturn(null);

    index.handleCommit(commit(1_100L));

    verify(jdbc).update("DELETE FROM rosetta_address_tx_state");
  }

  private static CommitEvent<?> commit(long slot) {
    return CommitEvent.builder().metadata(EventMetadata.builder().slot(slot).block(1L).build()).build();
  }

}
