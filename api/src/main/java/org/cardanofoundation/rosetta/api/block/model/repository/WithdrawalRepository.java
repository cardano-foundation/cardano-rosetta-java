package org.cardanofoundation.rosetta.api.block.model.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import org.cardanofoundation.rosetta.api.block.model.entity.WithdrawalEntity;
import org.cardanofoundation.rosetta.api.block.model.entity.WithdrawalId;

@Repository
public interface WithdrawalRepository extends JpaRepository<WithdrawalEntity, WithdrawalId> {

  List<WithdrawalEntity> findByTxHashIn(List<String> txHashes);

  /**
   * The block of the latest non-zero reward withdrawal from {@code stakeAddress} in a slot after {@code afterSlot}.
   * Zero-value withdrawals (Plutus withdraw-zero) do not change the reward balance and are ignored.
   *
   * <p>Callers keep {@code afterSlot} within the current epoch: Postgres then combines {@code idx_withdrawal_address}
   * and {@code idx_withdrawal_slot}, about 1 ms for a typical address and 65 ms for the mainnet address with the most
   * withdrawals (2 million). Without the slot bound that address takes seconds.
   */
  @Query("""
      SELECT MAX(w.blockNumber) FROM WithdrawalEntity w
      WHERE w.address = :stakeAddress AND w.amount > 0 AND w.slot > :afterSlot
      """)
  Optional<Long> findLatestWithdrawalBlockNumber(@Param("stakeAddress") String stakeAddress,
                                                 @Param("afterSlot") long afterSlot);

}
