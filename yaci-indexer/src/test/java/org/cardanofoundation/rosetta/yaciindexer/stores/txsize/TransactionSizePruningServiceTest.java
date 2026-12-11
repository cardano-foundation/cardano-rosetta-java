package org.cardanofoundation.rosetta.yaciindexer.stores.txsize;

import java.util.Optional;

import com.bloxbean.cardano.yaci.store.common.domain.Cursor;
import com.bloxbean.cardano.yaci.store.common.service.CursorService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import org.cardanofoundation.rosetta.yaciindexer.stores.txsize.model.TransactionSizeRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransactionSizePruningServiceTest {

  private static final long SAFE_BLOCKS = 129_600;

  @Mock
  private TransactionSizeRepository repository;

  @Mock
  private CursorService cursorService;

  @Mock
  private TransactionTemplate transactionTemplate;

  private TransactionSizePruningService service;

  @BeforeEach
  void setUp() {
    service = new TransactionSizePruningService(repository, cursorService, transactionTemplate);
    ReflectionTestUtils.setField(service, "safeBlocks", SAFE_BLOCKS);
    // run each delete directly, as the transaction template would inside a transaction
    lenient().when(transactionTemplate.execute(any())).thenAnswer(invocation ->
        invocation.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
  }

  private void cursorAt(long block) {
    when(cursorService.getCursor()).thenReturn(Optional.of(Cursor.builder().block(block).build()));
  }

  @Nested
  class Cutoff {

    @Test
    void deletesEverythingBelowCursorMinusTheGraceWindowInBlockRanges() {
      cursorAt(200_000);                                   // cutoff = 200,000 - 129,600 = 70,400
      when(repository.findOldestBlockNumber()).thenReturn(69_000L);
      when(repository.deleteBlockRange(anyLong(), anyLong())).thenReturn(100);

      long deleted = service.prune();

      InOrder order = inOrder(repository);
      order.verify(repository).deleteBlockRange(69_000, 69_500);
      order.verify(repository).deleteBlockRange(69_500, 70_000);
      order.verify(repository).deleteBlockRange(70_000, 70_400);   // last range stops at the cutoff
      verify(repository, times(3)).deleteBlockRange(anyLong(), anyLong());
      assertThat(deleted).isEqualTo(300);
    }

    @Test
    void eachRangeIsDeletedInItsOwnTransaction() {
      cursorAt(200_000);
      when(repository.findOldestBlockNumber()).thenReturn(69_000L);

      service.prune();

      verify(transactionTemplate, times(3)).execute(any());
    }

    @Test
    void nothingIsDeletedWhenTheOldestSizeIsInsideTheGraceWindow() {
      cursorAt(200_000);
      when(repository.findOldestBlockNumber()).thenReturn(70_400L);

      assertThat(service.prune()).isZero();
      verify(repository, never()).deleteBlockRange(anyLong(), anyLong());
    }

    @Test
    void nothingIsDeletedWhenTheTableIsEmpty() {
      cursorAt(200_000);
      when(repository.findOldestBlockNumber()).thenReturn(null);

      assertThat(service.prune()).isZero();
      verify(repository, never()).deleteBlockRange(anyLong(), anyLong());
    }

    @Test
    void nothingIsDeletedWhileTheChainIsShorterThanTheGraceWindow() {
      cursorAt(SAFE_BLOCKS);

      assertThat(service.prune()).isZero();
      verifyNoInteractions(repository);
    }

    @Test
    void nothingIsDeletedBeforeTheIndexerHasACursor() {
      when(cursorService.getCursor()).thenReturn(Optional.empty());

      assertThat(service.prune()).isZero();
      verifyNoInteractions(repository);
    }
  }

  @Nested
  class Concurrency {

    @Test
    void aRunStartedWhileAnotherIsInProgressIsSkipped() {
      cursorAt(200_000);
      when(repository.findOldestBlockNumber()).thenReturn(69_000L);
      long[] nested = new long[1];
      when(repository.deleteBlockRange(69_000, 69_500)).thenAnswer(invocation -> {
        nested[0] = service.prune();       // e.g. the epoch-change trigger firing during a scheduled run
        return 1;
      });

      service.prune();

      assertThat(nested[0]).isZero();
      verify(repository, times(1)).findOldestBlockNumber();
    }

    @Test
    void theNextRunIsNotBlockedAfterAFailedOne() {
      cursorAt(200_000);
      when(repository.findOldestBlockNumber()).thenThrow(new IllegalStateException("db down")).thenReturn(null);

      try {
        service.prune();
      } catch (IllegalStateException expected) {
        // the failure surfaces on the virtual thread; the guard must still be released
      }

      assertThat(service.prune()).isZero();
      verify(repository, times(2)).findOldestBlockNumber();
    }
  }

}
