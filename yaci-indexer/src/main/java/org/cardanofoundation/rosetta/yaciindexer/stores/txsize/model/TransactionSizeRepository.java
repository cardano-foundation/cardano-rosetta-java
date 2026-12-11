package org.cardanofoundation.rosetta.yaciindexer.stores.txsize.model;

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

  /** Deletes the sizes of transactions in blocks above the last stored block (none stored: everything). */
  @Modifying
  @Query(value = """
      DELETE FROM transaction_size
      WHERE block_number > COALESCE((SELECT MAX(number) FROM block), -1)
      """, nativeQuery = true)
  int deleteAboveLastStoredBlock();

}
