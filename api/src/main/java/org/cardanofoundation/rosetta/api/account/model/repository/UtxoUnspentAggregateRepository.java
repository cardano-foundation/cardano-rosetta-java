package org.cardanofoundation.rosetta.api.account.model.repository;

import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

import org.cardanofoundation.rosetta.api.account.model.domain.Amt;
import org.cardanofoundation.rosetta.api.account.model.domain.Utxo;

/**
 * Reads the unspent outputs of an address from the indexer-maintained {@code rosetta_utxo_unspent} table:
 * plain columns through jOOQ, no JPA entities (so no per-row entity snapshot or JSON deep copy) and no
 * {@code tx_input} probe per output. Run inside a REPEATABLE READ transaction.
 */
@Repository
public class UtxoUnspentAggregateRepository {

  private static final ObjectReader AMOUNTS_READER = new ObjectMapper().readerFor(new TypeReference<List<Amt>>() {});

  private final DSLContext dsl;

  public UtxoUnspentAggregateRepository(DSLContext dsl) {
    this.dsl = dsl;
  }

  /**
   * The unspent outputs of {@code address} at the latest indexed block, or empty when the table is not
   * bootstrapped or not yet at that block.
   */
  public Optional<List<Utxo>> findUnspentAtTip(String address) {
    boolean atTip = dsl.resultQuery("""
            SELECT 1 FROM rosetta_address_balance_state
            WHERE id = 1 AND last_block >= (SELECT max(number) FROM block)
            """)
        .fetchOptional()
        .isPresent();
    if (!atTip) {
      return Optional.empty();
    }
    List<Utxo> utxos = dsl.resultQuery("""
            SELECT tx_hash, output_index, amounts::text FROM rosetta_utxo_unspent WHERE owner_addr = ?
            """, address)
        .fetch(r -> Utxo.builder()
            .txHash(r.get(0, String.class))
            .outputIndex(r.get(1, Integer.class))
            .ownerAddr(address)
            .amounts(readAmounts(r.get(2, String.class)))
            .build());

    return Optional.of(utxos);
  }

  private static List<Amt> readAmounts(String json) {
    try {
      return AMOUNTS_READER.readValue(json);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Unreadable amounts in rosetta_utxo_unspent", e);
    }
  }

}
