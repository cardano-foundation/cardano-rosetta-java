package org.cardanofoundation.rosetta.api.block.service;

import java.util.Optional;
import javax.annotation.Nullable;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.cardanofoundation.rosetta.api.block.model.domain.Block;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockTx;
import org.cardanofoundation.rosetta.common.exception.ExceptionFactory;
import org.cardanofoundation.rosetta.common.services.ProtocolParamService;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BlockServiceImpl implements BlockService {

  private final LedgerBlockService ledgerBlockService;
  private final ProtocolParamService protocolParamService;

  /** Blocks deeper than this below the tip cannot be rolled back (Cardano security parameter k). */
  private static final long IMMUTABLE_DEPTH_BLOCKS = 2160;

  /** Spike: number of immutable blocks kept in memory, 0 = no cache. */
  @Value("${cardano.rosetta.BLOCK_CACHE_SIZE:0}")
  private long blockCacheSize;

  /** Immutable blocks by hash (and by "#number"), without the per-request pool deposit. Null when disabled. */
  @Nullable
  private Cache<String, Block> immutableBlocks;

  @PostConstruct
  void initCache() {
    if (blockCacheSize > 0) {
      immutableBlocks = Caffeine.newBuilder().maximumSize(blockCacheSize).recordStats().build();
      log.info("Immutable block cache enabled, size {}", blockCacheSize);
    }
  }

  @Override
  public Block findBlock(Long index, String hash) {
    log.debug("[block] Looking for block: hash={}, index={}", hash, index);

    Optional<Block> blockOpt = findCachedOrLoad(index, hash);
    if (blockOpt.isPresent()) {
      var block = blockOpt.get();
      log.debug("Block was found, hash={}", block.getHash());

      block.setPoolDeposit(String.valueOf(protocolParamService.findProtocolParameters().getPoolDeposit()));
      log.debug("full data {}", block);

      return block;
    }

    log.error("Block was not found");

    throw ExceptionFactory.blockNotFoundException();
  }

  /**
   * Looks the block up in the immutable-block cache first. Only blocks at least k blocks below the tip are cached:
   * they cannot be rolled back, so the cached block is what the database would return. The returned block is a
   * copy, because the caller sets the pool deposit on it.
   */
  private Optional<Block> findCachedOrLoad(@Nullable Long index, @Nullable String hash) {
    Cache<String, Block> cache = immutableBlocks;
    if (cache == null || (index == null && hash == null)) {
      return ledgerBlockService.findBlock(index, hash);
    }
    String key = hash != null ? hash : "#" + index;
    Block cached = cache.getIfPresent(key);
    if (cached != null && (index == null || index.equals(cached.getNumber()))) {
      return Optional.of(copyOf(cached));
    }
    Optional<Block> loaded = ledgerBlockService.findBlock(index, hash);
    loaded.filter(this::isImmutable).ifPresent(block -> {
      Block entry = copyOf(block);
      cache.put(block.getHash(), entry);
      cache.put("#" + block.getNumber(), entry);
    });

    return loaded;
  }

  private boolean isImmutable(Block block) {
    return block.getNumber() != null
        && block.getNumber() <= ledgerBlockService.findLatestBlockIdentifier().getNumber() - IMMUTABLE_DEPTH_BLOCKS;
  }

  private static Block copyOf(Block block) {
    return Block.builder()
        .hash(block.getHash())
        .number(block.getNumber())
        .createdAt(block.getCreatedAt())
        .previousBlockHash(block.getPreviousBlockHash())
        .previousBlockNumber(block.getPreviousBlockNumber())
        .transactionsCount(block.getTransactionsCount())
        .epochNo(block.getEpochNo())
        .createdBy(block.getCreatedBy())
        .size(block.getSize())
        .slotNo(block.getSlotNo())
        .transactions(block.getTransactions())
        .otherTransactions(block.getOtherTransactions())
        .build();
  }

  @Override
  public BlockTx getBlockTransaction(Long blockId, String blockHash, String txHash) {
    return ledgerBlockService
        .findTransactionByBlock(blockId, blockHash, txHash)
        .orElseThrow(ExceptionFactory::transactionNotFound);
  }

}
