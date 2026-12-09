package org.cardanofoundation.rosetta.api.common.service;

import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import com.bloxbean.cardano.client.account.Account;
import com.bloxbean.cardano.client.common.model.Networks;
import com.bloxbean.cardano.client.exception.CborSerializationException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.util.ReflectionTestUtils;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import org.cardanofoundation.rosetta.api.IntegrationTest;
import org.cardanofoundation.rosetta.api.common.model.AssetFingerprint;
import org.cardanofoundation.rosetta.api.common.model.TokenMetadataFields;
import org.cardanofoundation.rosetta.api.common.model.repository.TokenMetadataRepository;
import org.cardanofoundation.rosetta.api.common.model.TokenRegistryCurrencyData;
import com.bloxbean.cardano.yaci.store.extensions.assetstore.cip68.storage.impl.model.Cip68Metadata;
import com.bloxbean.cardano.yaci.store.extensions.assetstore.cip68.storage.impl.repository.Cip68MetadataRepository;
import org.cardanofoundation.rosetta.testgenerator.transactions.impl.Step4_Cip68Transactions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.cardanofoundation.rosetta.testgenerator.common.TestConstants.*;

/**
 * CIP-68 token metadata read from the devkit fixture (cip68_metadata, written by yaci-store
 * assets-ext from the tokens minted by the test-data-generator's Step4_Cip68Transactions).
 * <p>
 * Uses the real {@link TokenQueryServiceImpl}: the integration test context replaces the
 * {@code TokenQueryService} with a mock ({@code TestConfig}), so the real bean is injected by name
 * ({@code @Qualifier} is copied to the Lombok constructor by {@code lombok.config}).
 */
@RequiredArgsConstructor
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class TokenQueryServiceImplIntTest extends IntegrationTest {

  private static final String REFERENCE_NFT_PREFIX = "000643b0";
  private static final String FT_PREFIX = "0014df10";   // 333
  private static final String RFT_PREFIX = "001bc280";  // 444

  @Qualifier("tokenQueryServiceImpl")
  private final TokenQueryServiceImpl tokenQueryService;

  private final Cip68MetadataRepository cip68MetadataRepository;

  private final TokenMetadataRepository tokenMetadataRepository;

  private String policyId;

  @BeforeEach
  void setUp() throws CborSerializationException {
    policyId = Step4_Cip68Transactions.cip68PolicyScript(
        new Account(Networks.testnet(), SENDER_1_MNEMONIC)).getPolicyId();
    ReflectionTestUtils.setField(tokenQueryService, "tokenRegistryEnabled", true);
    ReflectionTestUtils.setField(tokenQueryService, "logoEnabled", true);
  }

  @AfterEach
  void tearDown() {
    ReflectionTestUtils.setField(tokenQueryService, "tokenRegistryEnabled", false);
    ReflectionTestUtils.setField(tokenQueryService, "logoEnabled", false);
  }

  private static String hex(String name) {
    return HexFormat.of().formatHex(name.getBytes());
  }

  @Nested
  @DisplayName("devkit fixture")
  class FixtureTests {

    @Test
    @DisplayName("Contains the reference NFT datums of the 333 and 444 tokens")
    void fixtureContainsReferenceNftDatumsForBothTokens() {
      List<Cip68Metadata> rows = cip68MetadataRepository.findLatestByConcatenatedKeys(List.of(
          policyId + REFERENCE_NFT_PREFIX + hex(CIP68_FT_NAME),
          policyId + REFERENCE_NFT_PREFIX + hex(CIP68_RFT_NAME)));

      assertThat(rows).extracting(Cip68Metadata::getLabel).containsExactlyInAnyOrder(333, 444);
    }
  }

  @Nested
  @DisplayName("CIP-68 metadata resolution (token registry enabled, logo fetch on)")
  class Cip68ResolutionTests {

    @Test
    @DisplayName("Resolves a 333 fungible token from its reference NFT")
    void resolvesFungibleToken333FromItsReferenceNft() {
      AssetFingerprint ft = AssetFingerprint.of(policyId, FT_PREFIX + hex(CIP68_FT_NAME));

      TokenRegistryCurrencyData data = tokenQueryService.queryMetadataBatch(List.of(ft)).get(ft);

      assertThat(data.getDecimals()).isEqualTo(CIP68_FT_DECIMALS);
      assertThat(data.getName()).isEqualTo(CIP68_FT_NAME);
      assertThat(data.getTicker()).isEqualTo(CIP68_FT_TICKER);
      assertThat(data.getDescription()).isEqualTo(CIP68_FT_DESCRIPTION);
      assertThat(data.getUrl()).isEqualTo(CIP68_FT_URL);
      assertThat(data.getLogo()).isNotNull();
      assertThat(data.getLogo().getValue()).isEqualTo(CIP68_FT_LOGO);
      assertThat(data.getLogo().getFormat()).isEqualTo(TokenRegistryCurrencyData.LogoFormat.URL);
    }

    @Test
    @DisplayName("Resolves a 444 rich fungible token and serves its image as the logo")
    void resolvesRichFungibleToken444WithImageAsLogo() {
      AssetFingerprint rft = AssetFingerprint.of(policyId, RFT_PREFIX + hex(CIP68_RFT_NAME));

      TokenRegistryCurrencyData data = tokenQueryService.queryMetadataBatch(List.of(rft)).get(rft);

      assertThat(data.getDecimals()).isEqualTo(CIP68_RFT_DECIMALS);
      assertThat(data.getName()).isEqualTo(CIP68_RFT_NAME);
      assertThat(data.getDescription()).isEqualTo(CIP68_RFT_DESCRIPTION);
      assertThat(data.getLogo()).isNotNull();
      assertThat(data.getLogo().getValue()).isEqualTo(CIP68_RFT_IMAGE);
      assertThat(data.getLogo().getFormat()).isEqualTo(TokenRegistryCurrencyData.LogoFormat.URL);
    }

    @Test
    @DisplayName("Resolves both tokens in one batch and defaults an unknown token to 0 decimals")
    void resolvesBothTokensInOneBatchAndDefaultsUnknownTokenToZeroDecimals() {
      AssetFingerprint ft = AssetFingerprint.of(policyId, FT_PREFIX + hex(CIP68_FT_NAME));
      AssetFingerprint rft = AssetFingerprint.of(policyId, RFT_PREFIX + hex(CIP68_RFT_NAME));
      AssetFingerprint unknown = AssetFingerprint.of(policyId, FT_PREFIX + hex("NotMinted"));

      Map<AssetFingerprint, TokenRegistryCurrencyData> result =
          tokenQueryService.queryMetadataBatch(List.of(ft, rft, unknown));

      assertThat(result.get(ft).getDecimals()).isEqualTo(CIP68_FT_DECIMALS);
      assertThat(result.get(rft).getDecimals()).isEqualTo(CIP68_RFT_DECIMALS);
      assertThat(result.get(unknown).getDecimals()).isZero();
      assertThat(result.get(unknown).getName()).isNull();
    }
  }

  @Nested
  @DisplayName("Token registry disabled (TOKEN_REGISTRY_ENABLED=false)")
  class TokenRegistryDisabledTests {

    @Test
    @DisplayName("Serves only decimals")
    void servesOnlyDecimalsWhenTokenRegistryIsDisabled() {
      ReflectionTestUtils.setField(tokenQueryService, "tokenRegistryEnabled", false);
      AssetFingerprint ft = AssetFingerprint.of(policyId, FT_PREFIX + hex(CIP68_FT_NAME));

      TokenRegistryCurrencyData data = tokenQueryService.queryMetadataBatch(List.of(ft)).get(ft);

      assertThat(data.getDecimals()).isEqualTo(CIP68_FT_DECIMALS);
      assertThat(data.getName()).isNull();
      assertThat(data.getLogo()).isNull();
    }
  }

  @Nested
  @DisplayName("TokenMetadataRepository column projection")
  class ProjectedQueryTests {

    @Test
    @DisplayName("Returns the same latest CIP-68 rows as the yaci-store repository")
    void projectedCip68QueryReturnsTheSameLatestRowsAsYaciStore() {
      List<String> keys = List.of(
          policyId + REFERENCE_NFT_PREFIX + hex(CIP68_FT_NAME),
          policyId + REFERENCE_NFT_PREFIX + hex(CIP68_RFT_NAME),
          policyId + REFERENCE_NFT_PREFIX + hex("NotMinted"));

      List<Cip68Metadata> expected = cip68MetadataRepository.findLatestByConcatenatedKeys(keys);
      List<Cip68Metadata> actual =
          tokenMetadataRepository.findLatestCip68ByConcatenatedKeys(keys, TokenMetadataFields.DETAILS_AND_LOGO);

      assertThat(actual)
          .usingRecursiveFieldByFieldElementComparatorOnFields(
              "policyId", "assetName", "decimals", "name", "description", "ticker", "url", "version", "logo", "image")
          .containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    @DisplayName("DECIMALS reads no other column")
    void decimalsOnlyQueryLeavesEveryOtherColumnUnread() {
      List<Cip68Metadata> rows = tokenMetadataRepository.findLatestCip68ByConcatenatedKeys(
          List.of(policyId + REFERENCE_NFT_PREFIX + hex(CIP68_FT_NAME)), TokenMetadataFields.DECIMALS);

      assertThat(rows).singleElement().satisfies(row -> {
        assertThat(row.getDecimals()).isEqualTo((long) CIP68_FT_DECIMALS);
        assertThat(row.getName()).isNull();
        assertThat(row.getLogo()).isNull();
        assertThat(row.getImage()).isNull();
        assertThat(row.getDatum()).isNull();
      });
    }

    @Test
    @DisplayName("DETAILS reads neither logo nor image")
    void detailsQueryLeavesLogoAndImageUnread() {
      List<Cip68Metadata> rows = tokenMetadataRepository.findLatestCip68ByConcatenatedKeys(
          List.of(policyId + REFERENCE_NFT_PREFIX + hex(CIP68_FT_NAME)), TokenMetadataFields.DETAILS);

      assertThat(rows).singleElement().satisfies(row -> {
        assertThat(row.getName()).isEqualTo(CIP68_FT_NAME);
        assertThat(row.getLogo()).isNull();
        assertThat(row.getImage()).isNull();
      });
    }
  }
}
