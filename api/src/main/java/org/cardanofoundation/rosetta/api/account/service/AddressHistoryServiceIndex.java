package org.cardanofoundation.rosetta.api.account.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.jooq.DSLContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.cardanofoundation.rosetta.api.account.model.repository.AddressUtxoRepository;

/**
 * Spike: address history from the indexer-maintained {@code rosetta_address_tx} index, one index range scan
 * instead of the output and input queries over {@code address_utxo} and {@code tx_input}.
 * Until the index is bootstrapped it answers like {@link AddressHistoryServiceHibernate}.
 */
@Slf4j
@Primary
@Service
@Profile("!h2 & !test-integration")
@ConditionalOnProperty(name = "cardano.rosetta.ADDRESS_TX_INDEX_ENABLED", havingValue = "true")
@RequiredArgsConstructor
public class AddressHistoryServiceIndex implements AddressHistoryService {

  private final DSLContext dsl;
  private final AddressUtxoRepository addressUtxoRepository;

  @Override
  @Transactional(readOnly = true)
  public List<String> findCompleteTransactionHistoryByAddress(String address) {
    boolean bootstrapped = dsl.resultQuery("SELECT 1 FROM rosetta_address_tx_state WHERE id = 1").fetchOptional().isPresent();
    if (bootstrapped) {
      return dsl.resultQuery("SELECT DISTINCT tx_hash FROM rosetta_address_tx WHERE address = ?", address)
          .fetch(0, String.class);
    }
    log.debug("Address tx index not bootstrapped yet, reading address_utxo and tx_input");
    Set<String> transactions = new LinkedHashSet<>(addressUtxoRepository.findOutputTransactionsByAddress(address));
    transactions.addAll(addressUtxoRepository.findInputTransactionsByAddress(address));

    return List.copyOf(transactions);
  }

}
