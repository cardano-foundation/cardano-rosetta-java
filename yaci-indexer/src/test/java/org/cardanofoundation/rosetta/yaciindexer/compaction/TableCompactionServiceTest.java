package org.cardanofoundation.rosetta.yaciindexer.compaction;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import com.bloxbean.cardano.yaci.store.common.domain.SyncStatus;
import com.bloxbean.cardano.yaci.store.core.service.SyncStatusService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.cardanofoundation.rosetta.yaciindexer.indexes.IndexLifecycleState;
import org.cardanofoundation.rosetta.yaciindexer.indexes.IndexService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TableCompactionServiceTest {

  private static final long GB = 1024L * 1024 * 1024;
  private static final Instant NOW = Instant.parse("2026-12-14T03:00:00Z");
  private static final Duration LOCK_TIMEOUT = Duration.ofSeconds(5);

  @Mock
  private CompactionRepository repository;

  @Mock
  private SyncStatusService syncStatusService;

  @Mock
  private IndexService indexService;

  private TableCompactionService service(LocalTime windowStart, LocalTime windowEnd) {
    var settings = new CompactionSettings(List.of("address_utxo", "tx_input"), 3, GB, Duration.ofDays(7),
        windowStart, windowEnd, LOCK_TIMEOUT);
    var service = new TableCompactionService(repository, settings, syncStatusService, indexService);
    service.setClock(Clock.fixed(NOW, ZoneOffset.UTC));
    return service;
  }

  private TableCompactionService service;

  @BeforeEach
  void setUp() {
    service = service(null, null);
  }

  private void atTipWithIndexesReady() {
    when(syncStatusService.getSyncStatus()).thenReturn(SyncStatus.builder().synced(true).build());
    lenient().when(indexService.getState()).thenReturn(IndexLifecycleState.READY);
  }

  private void sizes(String table, TableSize before, TableSize after) {
    when(repository.measure(table)).thenReturn(Optional.of(before), Optional.of(after));
  }

  @Nested
  class Preconditions {

    @Test
    void nothingRunsBeforeTheIndexerIsAtTip() {
      when(syncStatusService.getSyncStatus()).thenReturn(SyncStatus.builder().synced(false).build());

      assertThat(service.checkTables()).isEmpty();
      verifyNoInteractions(repository);
    }

    @Test
    void nothingRunsWhileTheRosettaIndexesAreBeingBuilt() {
      when(syncStatusService.getSyncStatus()).thenReturn(SyncStatus.builder().synced(true).build());
      when(indexService.getState()).thenReturn(IndexLifecycleState.APPLYING);

      assertThat(service.checkTables()).isEmpty();
      verifyNoInteractions(repository);
    }

    @Test
    void nothingRunsOutsideTheWindow() {
      atTipWithIndexesReady();
      TableCompactionService windowed = service(LocalTime.of(22, 0), LocalTime.of(2, 0)); // NOW is 03:00 UTC

      assertThat(windowed.checkTables()).isEmpty();
      verifyNoInteractions(repository);
    }
  }

  @Nested
  class Pass {

    @Test
    void aBloatedTableIsAnalyzedMeasuredRepackedAndRecorded() {
      atTipWithIndexesReady();
      sizes("address_utxo", new TableSize("address_utxo", 238 * GB, 17 * GB),
          new TableSize("address_utxo", 10 * GB, 16 * GB));
      when(repository.measure("tx_input")).thenReturn(Optional.of(new TableSize("tx_input", 1 * GB, 1 * GB)));

      List<TableCompactionService.Result> results = service.checkTables();

      assertThat(results).extracting(TableCompactionService.Result::table, TableCompactionService.Result::action)
          .containsExactly(
              org.assertj.core.groups.Tuple.tuple("address_utxo", TableCompactionService.Action.COMPACTED),
              org.assertj.core.groups.Tuple.tuple("tx_input", TableCompactionService.Action.SKIPPED));
      InOrder order = inOrder(repository);
      order.verify(repository).analyze("address_utxo");
      order.verify(repository).measure("address_utxo");
      order.verify(repository).repackConcurrently("address_utxo", LOCK_TIMEOUT);
      order.verify(repository).recordCompaction("address_utxo", NOW, 238 * GB, 10 * GB);
      verify(repository, never()).repackConcurrently(eq("tx_input"), any());
    }

    @Test
    void aTableCompactedRecentlyIsNotRepackedAgain() {
      atTipWithIndexesReady();
      when(repository.measure(anyString())).thenReturn(Optional.of(new TableSize("t", 238 * GB, 17 * GB)));
      when(repository.lastCompactedAt(anyString())).thenReturn(Optional.of(NOW.minus(Duration.ofDays(1))));

      assertThat(service.checkTables()).extracting(TableCompactionService.Result::action)
          .containsOnly(TableCompactionService.Action.SKIPPED);
      verify(repository, never()).repackConcurrently(anyString(), any());
    }

    @Test
    void aLockTimeoutIsReportedAndTheNextTableIsStillChecked() {
      atTipWithIndexesReady();
      when(repository.measure(anyString())).thenReturn(Optional.of(new TableSize("t", 238 * GB, 17 * GB)));
      doThrow(new CompactionRepository.LockNotAvailableException("lock not granted", null))
          .when(repository).repackConcurrently("address_utxo", LOCK_TIMEOUT);

      List<TableCompactionService.Result> results = service.checkTables();

      assertThat(results).extracting(TableCompactionService.Result::action)
          .containsExactly(TableCompactionService.Action.LOCK_TIMEOUT, TableCompactionService.Action.COMPACTED);
      verify(repository, never()).recordCompaction(eq("address_utxo"), any(), anyLong(), anyLong());
    }

    @Test
    void aFailureIsReportedAndTheNextTableIsStillChecked() {
      atTipWithIndexesReady();
      when(repository.measure("address_utxo")).thenThrow(new IllegalStateException("db down"));
      when(repository.measure("tx_input")).thenReturn(Optional.of(new TableSize("tx_input", 1 * GB, 1 * GB)));

      assertThat(service.checkTables()).extracting(TableCompactionService.Result::action)
          .containsExactly(TableCompactionService.Action.FAILED, TableCompactionService.Action.SKIPPED);
    }

    @Test
    void aMissingTableIsSkipped() {
      atTipWithIndexesReady();
      when(repository.measure(anyString())).thenReturn(Optional.empty());

      assertThat(service.checkTables()).extracting(TableCompactionService.Result::reason)
          .containsOnly("table not found");
    }

    @Test
    void aPassStartedWhileAnotherRunsDoesNothing() {
      atTipWithIndexesReady();
      List<List<TableCompactionService.Result>> nested = new java.util.ArrayList<>();
      when(repository.measure("address_utxo")).thenAnswer(invocation -> {
        nested.add(service.checkTables());
        return Optional.empty();
      });
      when(repository.measure("tx_input")).thenReturn(Optional.empty());

      service.checkTables();

      assertThat(nested).containsExactly(List.of());
    }
  }

}
