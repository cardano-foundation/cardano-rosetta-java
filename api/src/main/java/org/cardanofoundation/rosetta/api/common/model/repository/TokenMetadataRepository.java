package org.cardanofoundation.rosetta.api.common.model.repository;

import lombok.RequiredArgsConstructor;
import org.cardanofoundation.rosetta.api.common.model.TokenMetadataFields;
import com.bloxbean.cardano.yaci.store.extensions.assetstore.cip26.storage.impl.model.Cip26Metadata;
import com.bloxbean.cardano.yaci.store.extensions.assetstore.cip68.storage.impl.model.Cip68Metadata;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Table;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Gatherers;
import java.util.stream.Stream;

import org.cardanofoundation.rosetta.api.jooq.tables.records.Cip26MetadataRecord;
import org.cardanofoundation.rosetta.api.jooq.tables.records.Cip68MetadataRecord;

import static org.cardanofoundation.rosetta.api.jooq.Tables.CIP26_METADATA;
import static org.cardanofoundation.rosetta.api.jooq.Tables.CIP68_METADATA;
import static org.jooq.impl.DSL.rowNumber;

/**
 * Reads token metadata from the {@code cip26_metadata} and {@code cip68_metadata} tables written by
 * yaci-store assets-ext, selecting only the columns of the requested {@link TokenMetadataFields}.
 * <p>
 * The yaci-store JPA repositories always load whole rows: the CIP-26 and CIP-68 logo and image (base64 of up to
 * ~87 KB, kept in TOAST), the CIP-68 {@code datum}, and the {@code properties} and {@code validation_errors} JSONB,
 * which Hibernate also parses. Rosetta serves none of {@code datum}, {@code properties} or {@code validation_errors},
 * and with the default configuration only {@code decimals}, so they are not read here.
 * <p>
 * The rows are returned as detached yaci-store entities with only the selected columns set: they are value
 * holders for the merge in {@code TokenQueryServiceImpl}, never persisted.
 * <p>
 * Key lists are split into queries of at most {@value #MAX_KEYS_PER_QUERY} keys, so an address holding tens of
 * thousands of tokens stays well below the bind parameter limits of the JDBC drivers.
 */
@Repository
@RequiredArgsConstructor
public class TokenMetadataRepository {

    static final int MAX_KEYS_PER_QUERY = 1000;
    private static final int POLICY_ID_HEX_LENGTH = 56;

    // columns read at each TokenMetadataFields level (each level adds to the previous one)
    private static final List<Field<?>> CIP26_DECIMALS_COLUMNS =
            List.of(CIP26_METADATA.SUBJECT, CIP26_METADATA.DECIMALS);
    private static final List<Field<?>> CIP26_DETAILS_COLUMNS =
            List.of(CIP26_METADATA.NAME, CIP26_METADATA.DESCRIPTION, CIP26_METADATA.TICKER, CIP26_METADATA.URL);
    private static final List<Field<?>> CIP26_LOGO_COLUMNS = List.of(CIP26_METADATA.LOGO);

    private static final List<Field<?>> CIP68_DECIMALS_COLUMNS =
            List.of(CIP68_METADATA.POLICY_ID, CIP68_METADATA.ASSET_NAME, CIP68_METADATA.DECIMALS);
    private static final List<Field<?>> CIP68_DETAILS_COLUMNS = List.of(CIP68_METADATA.NAME,
            CIP68_METADATA.DESCRIPTION, CIP68_METADATA.TICKER, CIP68_METADATA.URL, CIP68_METADATA.VERSION);
    // a 333 and a 444 token share one reference NFT: the logo serves the 333, the image the 444
    private static final List<Field<?>> CIP68_LOGO_COLUMNS = List.of(CIP68_METADATA.LOGO, CIP68_METADATA.IMAGE);

    private final DSLContext dsl;

    /**
     * CIP-26 rows for the given subjects. With {@link TokenMetadataFields#DECIMALS} only rows with
     * {@code decimals} are returned, as a row without it has nothing to contribute.
     */
    public List<Cip26Metadata> findCip26BySubjects(Collection<String> subjects, TokenMetadataFields fields) {
        List<Field<?>> columns = columns(fields, CIP26_DECIMALS_COLUMNS, CIP26_DETAILS_COLUMNS, CIP26_LOGO_COLUMNS);

        return inChunks(subjects, chunk -> dsl.select(columns)
                .from(CIP26_METADATA)
                .where(fields.includesDetails()
                        ? CIP26_METADATA.SUBJECT.in(chunk)
                        : CIP26_METADATA.SUBJECT.in(chunk).and(CIP26_METADATA.DECIMALS.isNotNull()))
                .fetchInto(CIP26_METADATA)
                .map(TokenMetadataRepository::toCip26));
    }

    /**
     * The latest CIP-68 reference NFT row (highest slot, then tx index) for each {@code policy_id || asset_name} key.
     */
    public List<Cip68Metadata> findLatestCip68ByConcatenatedKeys(Collection<String> concatenatedKeys,
                                                                 TokenMetadataFields fields) {
        List<Field<?>> columns = columns(fields, CIP68_DECIMALS_COLUMNS, CIP68_DETAILS_COLUMNS, CIP68_LOGO_COLUMNS);

        return inChunks(concatenatedKeys, chunk -> {
            // One index scan over both key columns; the two lists match their cross product, so the concatenated
            // keys keep only the requested pairs. Measured faster than a (policy_id, asset_name) IN ((?, ?), ...)
            // row-value list, which PostgreSQL runs as one index lookup per pair.
            List<String> policyIds = distinct(chunk, key -> key.substring(0, POLICY_ID_HEX_LENGTH));
            List<String> assetNames = distinct(chunk, key -> key.substring(POLICY_ID_HEX_LENGTH));
            Condition requestedKeys = CIP68_METADATA.POLICY_ID.in(policyIds)
                    .and(CIP68_METADATA.ASSET_NAME.in(assetNames))
                    .and(CIP68_METADATA.POLICY_ID.concat(CIP68_METADATA.ASSET_NAME).in(chunk));

            // A derived table, not QUALIFY: jOOQ emulates QUALIFY (PostgreSQL has none) only in its commercial editions
            Field<Integer> rowNumber = rowNumber().over()
                    .partitionBy(CIP68_METADATA.POLICY_ID, CIP68_METADATA.ASSET_NAME)
                    .orderBy(CIP68_METADATA.SLOT.desc(), CIP68_METADATA.TX_INDEX.desc())
                    .as("rn");
            Table<?> ranked = dsl.select(columns)
                    .select(rowNumber)
                    .from(CIP68_METADATA)
                    .where(requestedKeys)
                    .asTable("ranked");

            return dsl.select(ranked.fields(columns.toArray(Field[]::new)))
                    .from(ranked)
                    .where(ranked.field(rowNumber).eq(1))
                    .fetchInto(CIP68_METADATA)
                    .map(TokenMetadataRepository::toCip68);
        });
    }

    /** Columns that were not selected are {@code null} in the record. */
    private static Cip26Metadata toCip26(Cip26MetadataRecord r) {
        Cip26Metadata metadata = new Cip26Metadata();
        metadata.setSubject(r.getSubject());
        metadata.setDecimals(r.getDecimals());
        metadata.setName(r.getName());
        metadata.setDescription(r.getDescription());
        metadata.setTicker(r.getTicker());
        metadata.setUrl(r.getUrl());
        metadata.setLogo(r.getLogo());

        return metadata;
    }

    /** Columns that were not selected are {@code null} in the record. */
    private static Cip68Metadata toCip68(Cip68MetadataRecord r) {
        return Cip68Metadata.builder()
                .policyId(r.getPolicyId())
                .assetName(r.getAssetName())
                .decimals(r.getDecimals())
                .name(r.getName())
                .description(r.getDescription())
                .ticker(r.getTicker())
                .url(r.getUrl())
                .version(r.getVersion())
                .logo(r.getLogo())
                .image(r.getImage())
                .build();
    }

    private static List<Field<?>> columns(TokenMetadataFields fields,
                                          List<Field<?>> decimals,
                                          List<Field<?>> details,
                                          List<Field<?>> logo) {
        return Stream.of(
                        decimals,
                        fields.includesDetails() ? details : List.<Field<?>>of(),
                        fields.includesLogo() ? logo : List.<Field<?>>of())
                .flatMap(List::stream)
                .toList();
    }

    private static List<String> distinct(List<String> keys, UnaryOperator<String> part) {
        return keys.stream().map(part).distinct().toList();
    }

    private static <K, T> List<T> inChunks(Collection<K> keys, Function<List<K>, List<T>> query) {
        return keys.stream()
                .gather(Gatherers.windowFixed(MAX_KEYS_PER_QUERY))
                .flatMap(chunk -> query.apply(chunk).stream())
                .toList();
    }

}
