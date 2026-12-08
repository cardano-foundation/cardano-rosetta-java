package org.cardanofoundation.rosetta.api.common.model.repository;

import lombok.RequiredArgsConstructor;
import org.cardanofoundation.rosetta.api.common.model.TokenMetadataFields;
import com.bloxbean.cardano.yaci.store.extensions.assetstore.cip26.storage.impl.model.Cip26Metadata;
import com.bloxbean.cardano.yaci.store.extensions.assetstore.cip68.storage.impl.model.Cip68Metadata;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Row2;
import org.jooq.Table;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.row;
import static org.jooq.impl.DSL.rowNumber;
import static org.jooq.impl.DSL.table;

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

    private static final Table<Record> CIP26_METADATA = table(name("cip26_metadata"));
    private static final Field<String> CIP26_SUBJECT = field(name("subject"), String.class);

    private static final Table<Record> CIP68_METADATA = table(name("cip68_metadata"));
    private static final Field<String> CIP68_POLICY_ID = field(name("policy_id"), String.class);
    private static final Field<String> CIP68_ASSET_NAME = field(name("asset_name"), String.class);
    private static final Field<Long> CIP68_SLOT = field(name("slot"), Long.class);
    private static final Field<Integer> CIP68_TX_INDEX = field(name("tx_index"), Integer.class);
    private static final Field<Long> CIP68_VERSION = field(name("version"), Long.class);
    private static final Field<String> CIP68_IMAGE = field(name("image"), String.class);
    private static final Field<Integer> ROW_NUMBER = field(name("rn"), Integer.class);

    // columns of the same name and type in both tables
    private static final Field<Long> DECIMALS = field(name("decimals"), Long.class);
    private static final Field<String> NAME = field(name("name"), String.class);
    private static final Field<String> DESCRIPTION = field(name("description"), String.class);
    private static final Field<String> TICKER = field(name("ticker"), String.class);
    private static final Field<String> URL = field(name("url"), String.class);
    private static final Field<String> LOGO = field(name("logo"), String.class);

    private final DSLContext dsl;

    /**
     * CIP-26 rows for the given subjects. With {@link TokenMetadataFields#DECIMALS} only rows with
     * {@code decimals} are returned, as a row without it has nothing to contribute.
     */
    public List<Cip26Metadata> findCip26BySubjects(Collection<String> subjects, TokenMetadataFields fields) {
        List<Field<?>> columns = new ArrayList<>(List.of(CIP26_SUBJECT, DECIMALS));
        if (fields.includesDetails()) {
            columns.addAll(List.of(NAME, DESCRIPTION, TICKER, URL));
        }
        if (fields.includesLogo()) {
            columns.add(LOGO);
        }

        return inChunks(subjects, chunk -> {
            Condition condition = CIP26_SUBJECT.in(chunk);
            if (!fields.includesDetails()) {
                condition = condition.and(DECIMALS.isNotNull());
            }

            return dsl.select(columns)
                    .from(CIP26_METADATA)
                    .where(condition)
                    .fetch(r -> toCip26(r, fields));
        });
    }

    /**
     * The latest CIP-68 reference NFT row (highest slot, then tx index) for each {@code policy_id || asset_name} key.
     */
    public List<Cip68Metadata> findLatestCip68ByConcatenatedKeys(Collection<String> concatenatedKeys,
                                                                 TokenMetadataFields fields) {
        List<Field<?>> columns = new ArrayList<>(List.of(CIP68_POLICY_ID, CIP68_ASSET_NAME, DECIMALS));
        if (fields.includesDetails()) {
            columns.addAll(List.of(NAME, DESCRIPTION, TICKER, URL, CIP68_VERSION));
        }
        if (fields.includesLogo()) {
            // a 333 and a 444 token share one reference NFT: the logo serves the 333, the image the 444
            columns.addAll(List.of(LOGO, CIP68_IMAGE));
        }

        return inChunks(concatenatedKeys, chunk -> {
            List<Row2<String, String>> keys = chunk.stream()
                    .map(key -> row(key.substring(0, POLICY_ID_HEX_LENGTH), key.substring(POLICY_ID_HEX_LENGTH)))
                    .toList();

            Table<?> ranked = dsl.select(columns)
                    .select(rowNumber().over()
                            .partitionBy(CIP68_POLICY_ID, CIP68_ASSET_NAME)
                            .orderBy(CIP68_SLOT.desc(), CIP68_TX_INDEX.desc())
                            .as(ROW_NUMBER))
                    .from(CIP68_METADATA)
                    .where(row(CIP68_POLICY_ID, CIP68_ASSET_NAME).in(keys))
                    .asTable("ranked");

            return dsl.select(columns)
                    .from(ranked)
                    .where(ROW_NUMBER.eq(1))
                    .fetch(r -> toCip68(r, fields));
        });
    }

    private static Cip26Metadata toCip26(Record r, TokenMetadataFields fields) {
        Cip26Metadata metadata = new Cip26Metadata();
        metadata.setSubject(r.get(CIP26_SUBJECT));
        metadata.setDecimals(r.get(DECIMALS));
        if (fields.includesDetails()) {
            metadata.setName(r.get(NAME));
            metadata.setDescription(r.get(DESCRIPTION));
            metadata.setTicker(r.get(TICKER));
            metadata.setUrl(r.get(URL));
        }
        if (fields.includesLogo()) {
            metadata.setLogo(r.get(LOGO));
        }

        return metadata;
    }

    private static Cip68Metadata toCip68(Record r, TokenMetadataFields fields) {
        Cip68Metadata.Cip68MetadataBuilder builder = Cip68Metadata.builder()
                .policyId(r.get(CIP68_POLICY_ID))
                .assetName(r.get(CIP68_ASSET_NAME))
                .decimals(r.get(DECIMALS));
        if (fields.includesDetails()) {
            builder.name(r.get(NAME))
                    .description(r.get(DESCRIPTION))
                    .ticker(r.get(TICKER))
                    .url(r.get(URL))
                    .version(r.get(CIP68_VERSION));
        }
        if (fields.includesLogo()) {
            builder.logo(r.get(LOGO))
                    .image(r.get(CIP68_IMAGE));
        }

        return builder.build();
    }

    private static <K, T> List<T> inChunks(Collection<K> keys, Function<List<K>, List<T>> query) {
        List<K> all = List.copyOf(keys);
        List<T> result = new ArrayList<>();
        for (int from = 0; from < all.size(); from += MAX_KEYS_PER_QUERY) {
            result.addAll(query.apply(all.subList(from, Math.min(from + MAX_KEYS_PER_QUERY, all.size()))));
        }

        return result;
    }

}
