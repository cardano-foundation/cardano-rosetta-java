package org.cardanofoundation.rosetta.api.mempool.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import org.openapitools.client.model.Transaction;
import org.openapitools.client.model.TransactionIdentifier;

import org.cardanofoundation.rosetta.api.account.mapper.AddressUtxoEntityToUtxo;
import org.cardanofoundation.rosetta.api.account.model.domain.Utxo;
import org.cardanofoundation.rosetta.api.account.model.entity.AddressUtxoEntity;
import org.cardanofoundation.rosetta.api.account.model.repository.AddressUtxoRepository;
import org.cardanofoundation.rosetta.api.block.mapper.BlockMapper;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockTx;
import org.cardanofoundation.rosetta.api.block.model.entity.UtxoKey;
import org.cardanofoundation.rosetta.api.common.model.AssetFingerprint;
import org.cardanofoundation.rosetta.api.common.model.TokenRegistryCurrencyData;
import org.cardanofoundation.rosetta.api.common.service.TokenRegistryService;
import org.cardanofoundation.rosetta.common.exception.ExceptionFactory;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "cardano.rosetta.MEMPOOL_ENABLED", havingValue = "true")
public class MempoolServiceImpl implements MempoolService {

  private final MempoolMonitor mempoolMonitor;
  private final AddressUtxoRepository addressUtxoRepository;
  private final AddressUtxoEntityToUtxo addressUtxoEntityToUtxo;
  private final TokenRegistryService tokenRegistryService;
  private final BlockMapper blockMapper;

  @Override
  public List<TransactionIdentifier> getCurrentTransactionIdentifiers() {
    return mempoolMonitor.snapshot().transactions().keySet().stream()
        .map(hash -> TransactionIdentifier.builder().hash(hash).build())
        .toList();
  }

  @Override
  public Transaction getTransaction(String txHash) {
    Map<String, byte[]> mempool = mempoolMonitor.snapshot().transactions();
    byte[] txBytes = Optional.ofNullable(mempool.get(txHash)).orElseThrow(ExceptionFactory::transactionNotFound);
    BlockTx tx = MempoolTransactionDecoder.decode(txBytes);
    resolveInputs(tx, mempool);

    Map<AssetFingerprint, TokenRegistryCurrencyData> metadata = tokenRegistryService.fetchMetadataForBlockTx(tx);
    Transaction transaction = blockMapper.mapToRosettaTransactionWithMetadata(tx, metadata);
    // Not in a block yet: the Rosetta spec leaves the operation status out for mempool transactions.
    transaction.getOperations().forEach(operation -> operation.setStatus(null));

    return transaction;
  }

  /**
   * The transaction only references its inputs (tx hash, index): their address and amounts come from
   * {@code address_utxo} like for a block, or from the spent transaction's outputs when that one is itself still in
   * the mempool (chained transactions). An input found in neither (the indexer behind the node) stays unresolved.
   */
  private void resolveInputs(BlockTx tx, Map<String, byte[]> mempool) {
    List<String> spentTxHashes = tx.getInputs().stream().map(Utxo::getTxHash).distinct().toList();
    Map<UtxoKey, AddressUtxoEntity> indexed = addressUtxoRepository.findByTxHashIn(spentTxHashes).stream()
        .collect(Collectors.toMap(e -> new UtxoKey(e.getTxHash(), e.getOutputIndex()), Function.identity(),
            (first, second) -> first));

    for (Utxo input : tx.getInputs()) {
      AddressUtxoEntity entity = indexed.get(new UtxoKey(input.getTxHash(), input.getOutputIndex()));
      if (entity != null) {
        addressUtxoEntityToUtxo.overWriteDto(input, entity);
        continue;
      }
      byte[] parent = mempool.get(input.getTxHash());
      if (parent != null) {
        List<Utxo> parentOutputs = MempoolTransactionDecoder.decode(parent).getOutputs();
        if (input.getOutputIndex() < parentOutputs.size()) {
          Utxo spent = parentOutputs.get(input.getOutputIndex());
          input.setOwnerAddr(spent.getOwnerAddr());
          input.setAmounts(spent.getAmounts());
        }
      }
    }
  }

}
