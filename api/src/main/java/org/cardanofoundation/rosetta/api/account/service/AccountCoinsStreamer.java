package org.cardanofoundation.rosetta.api.account.service;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.jooq.Cursor;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.openapitools.client.model.BlockIdentifier;
import org.openapitools.client.model.Coin;
import org.openapitools.client.model.CurrencyRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import org.cardanofoundation.rosetta.api.account.mapper.AccountMapperUtil;
import org.cardanofoundation.rosetta.api.account.model.domain.Amt;
import org.cardanofoundation.rosetta.api.account.model.domain.Utxo;
import org.cardanofoundation.rosetta.api.block.model.domain.BlockIdentifierExtended;
import org.cardanofoundation.rosetta.api.block.service.LedgerBlockService;
import org.cardanofoundation.rosetta.api.common.model.AssetFingerprint;
import org.cardanofoundation.rosetta.api.common.model.TokenRegistryCurrencyData;
import org.cardanofoundation.rosetta.api.common.service.TokenRegistryService;

/**
 * Writes an {@code /account/coins} response to the output stream while reading the address's unspent outputs from a
 * database cursor, chunk by chunk, instead of building every coin in memory first. Each coin is mapped by
 * {@link AccountMapperUtil#mapUtxosToCoins} and serialized with Spring's {@link ObjectMapper}, so the bytes are the
 * same as the non-streamed response.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountCoinsStreamer {

  /** Rows per database round trip of the cursor. */
  private static final int FETCH_SIZE = 2_000;
  /** UTxOs per metadata lookup and mapping step. */
  private static final int CHUNK_SIZE = 1_000;

  private static final ObjectReader AMOUNTS_READER = new ObjectMapper().readerFor(new TypeReference<List<Amt>>() {});

  private static final String UNSPENT_BY_ADDRESS_SQL = """
      SELECT a.tx_hash, a.output_index, a.amounts::text
      FROM address_utxo a
      WHERE a.owner_addr = ?
        AND NOT EXISTS (SELECT 1 FROM tx_input i WHERE i.tx_hash = a.tx_hash AND i.output_index = a.output_index)
      """;

  private final DSLContext dsl;
  private final ObjectMapper objectMapper;
  private final LedgerBlockService ledgerBlockService;
  private final TokenRegistryService tokenRegistryService;
  private final AccountMapperUtil accountMapperUtil;

  /** Same snapshot for the block identifier and every chunk; the cursor needs a transaction to stream. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public void stream(String address, List<CurrencyRequest> currencies, OutputStream out) throws IOException {
    BlockIdentifierExtended latestBlock = ledgerBlockService.findLatestBlockIdentifier();
    int coins = 0;
    try (JsonGenerator json = objectMapper.getFactory().createGenerator(out);
         Cursor<Record> cursor = dsl.resultQuery(UNSPENT_BY_ADDRESS_SQL, address).fetchSize(FETCH_SIZE).fetchLazy()) {
      json.writeStartObject();
      json.writeFieldName("block_identifier");
      objectMapper.writeValue(json, new BlockIdentifier().index(latestBlock.getNumber()).hash(latestBlock.getHash()));
      json.writeArrayFieldStart("coins");
      List<Utxo> chunk = new ArrayList<>(CHUNK_SIZE);
      while (cursor.hasNext()) {
        chunk.add(toUtxo(cursor.fetchNext(), address, currencies));
        if (chunk.size() == CHUNK_SIZE) {
          coins += writeChunk(json, chunk);
          chunk.clear();
        }
      }
      coins += writeChunk(json, chunk);
      json.writeEndArray();
      json.writeEndObject();
    }
    log.debug("[accountCoins] streamed {} coins for address {}", coins, address);
  }

  private int writeChunk(JsonGenerator json, List<Utxo> chunk) throws IOException {
    if (chunk.isEmpty()) {
      return 0;
    }
    Map<AssetFingerprint, TokenRegistryCurrencyData> metadata = tokenRegistryService.fetchMetadataForUtxos(chunk);
    for (Coin coin : accountMapperUtil.mapUtxosToCoins(chunk, metadata)) {
      objectMapper.writeValue(json, coin);
    }
    json.flush();

    return chunk.size();
  }

  private static Utxo toUtxo(Record row, String address, List<CurrencyRequest> currencies) throws IOException {
    List<Amt> amounts = AMOUNTS_READER.readValue(row.get(2, String.class));

    return Utxo.builder()
        .txHash(row.get(0, String.class))
        .outputIndex(row.get(1, Integer.class))
        .ownerAddr(address)
        .amounts(currencies.isEmpty()
            ? amounts
            : amounts.stream().filter(amt -> LedgerAccountServiceImpl.isAmountMatchesCurrency(currencies, amt)).toList())
        .build();
  }

}
