package org.cardanofoundation.rosetta.api.block.service;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Slice;

import org.cardanofoundation.rosetta.api.block.model.domain.Block;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockIdentifierExtended;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockTx;
import org.cardanofoundation.rosetta.api.block.model.entity.TxnEntity;

public interface LedgerBlockService {

  /**
   * Returns a block by its number and hash. Including all populated Transactions.
   *
   * @param number block number
   * @param hash   block hash
   * @return the block if found or empty otherwise
   */
  Optional<Block> findBlock(Long number, String hash);


  /**
   * Returns a list of all transactions within a block. The UTXO aren't populated yet. They contain only the hash and the index.
   * @param number block number
   * @param hash block hash
   * @return the list of transactions
   */
  List<BlockTx> findTransactionsByBlock(Long number, String hash);

  Optional<BlockTx> findTransactionByBlock(Long number, String hash, String txHash);

  List<BlockTx> mapTxnEntitiesToBlockTxList(List<TxnEntity> txList);

  Page<BlockTx> mapTxnEntitiesToBlockTxList(Page<TxnEntity> txList);

  /**
   * Returns the latest block.
   * @return block domain model
   */
  Block findLatestBlock();

  /**
   * Returns the latest block identifier.
   * @return the latest block identifier
   */
  BlockIdentifierExtended findLatestBlockIdentifier();

  /**
   * Returns the oldest full block (block for which we have full data)
   * @return the oldest block identifier
   */
  BlockIdentifierExtended findOldestBlockIdentifier(BlockIdentifierExtended latestBlock);

  /**
   * Returns the genesis block identifier.
   * @return the genesis block identifier
   */
  BlockIdentifierExtended findGenesisBlockIdentifier();

  /**
   * Returns a block identifier by its number and hash.
   *
   * @param number block number
   * @param hash block hash
   * @return the block identifier if found or empty otherwise
   */
  Optional<BlockIdentifierExtended> findBlockIdentifier(Long number, String hash);

  /**
   * @return the first slot of the epoch of the given block, empty if the block is unknown or has no slot in epoch
   */
  Optional<Long> findEpochStartSlot(long blockNumber);

  /**
   * @return the number of the first block in the given slot or later, empty if there is none
   */
  Optional<Long> findFirstBlockNumberFromSlot(long slot);

  /**
   * @return the block of the latest non-zero reward withdrawal from the stake address in a slot after
   * {@code afterSlot}, empty if there is none. Keep {@code afterSlot} within the current epoch, see
   * {@code WithdrawalRepository#findLatestWithdrawalBlockNumber}.
   */
  Optional<Long> findLatestRewardWithdrawalBlock(String stakeAddress, long afterSlot);

}
