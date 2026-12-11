package org.cardanofoundation.rosetta.yaciindexer.stores.txsize.model;

import javax.annotation.Nullable;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface TransactionSizeRepository extends JpaRepository<TransactionSizeEntity, Long> {

  /**
   * Deletes the sizes of the transactions in blocks after the block at {@code slot} (the rollback point), using the
   * BRIN index on block_number. A rollback to before the first block deletes everything.
   */
  @Modifying
  @Query(value = """
      DELETE FROM transaction_size
      WHERE block_number > COALESCE((SELECT number FROM block WHERE slot <= :slot ORDER BY slot DESC LIMIT 1), -1)
      """, nativeQuery = true)
  int deleteAfterSlot(@Param("slot") long slot);

  /** The lowest block number with a stored size, or null when the table is empty. */
  @Nullable
  @Query("SELECT MIN(t.blockNumber) FROM TransactionSizeEntity t")
  Long findOldestBlockNumber();

  /** Deletes the sizes of the transactions in blocks {@code from} (inclusive) to {@code to} (exclusive). */
  @Modifying
  @Query(value = "DELETE FROM transaction_size WHERE block_number >= :from AND block_number < :to", nativeQuery = true)
  int deleteBlockRange(@Param("from") long from, @Param("to") long to);

}
