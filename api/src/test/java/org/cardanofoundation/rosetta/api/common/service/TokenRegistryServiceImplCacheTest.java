package org.cardanofoundation.rosetta.api.common.service;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import org.cardanofoundation.rosetta.api.common.model.AssetFingerprint;
import org.cardanofoundation.rosetta.api.common.model.TokenRegistryCurrencyData;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TokenRegistryServiceImplCacheTest {

  private static final String POLICY = "29d222ce763455e3d7a09a665ce554f00ac89d2e99a1a83d267170c6";
  private static final AssetFingerprint A = AssetFingerprint.of(POLICY, "4d494e");
  private static final AssetFingerprint B = AssetFingerprint.of(POLICY, "4d494f");

  @Mock
  private TokenQueryServiceImpl tokenQueryService;

  private TokenRegistryServiceImpl service;

  @BeforeEach
  void enableCache() {
    service = new TokenRegistryServiceImpl(tokenQueryService);
    ReflectionTestUtils.setField(service, "tokenMetadataCacheSize", 100L);
    service.initCache();
  }

  @Test
  void secondRequestForTheSameTokensDoesNotQueryAgain() {
    TokenRegistryCurrencyData data = TokenRegistryCurrencyData.builder().policyId(POLICY).decimals(0).build();
    when(tokenQueryService.queryMetadataBatch(Set.of(A))).thenReturn(Map.of(A, data));

    Map<AssetFingerprint, TokenRegistryCurrencyData> first = service.getTokenMetadataBatch(Set.of(A));
    Map<AssetFingerprint, TokenRegistryCurrencyData> second = service.getTokenMetadataBatch(Set.of(A));

    verify(tokenQueryService, times(1)).queryMetadataBatch(Set.of(A));
    assertThat(second).isEqualTo(first).containsEntry(A, data);
  }

  @Test
  void onlyTheMissingTokensAreQueried() {
    TokenRegistryCurrencyData a = TokenRegistryCurrencyData.builder().policyId(POLICY).decimals(0).build();
    TokenRegistryCurrencyData b = TokenRegistryCurrencyData.builder().policyId(POLICY).decimals(0).build();
    when(tokenQueryService.queryMetadataBatch(Set.of(A))).thenReturn(Map.of(A, a));
    when(tokenQueryService.queryMetadataBatch(Set.of(B))).thenReturn(Map.of(B, b));

    service.getTokenMetadataBatch(Set.of(A));
    Map<AssetFingerprint, TokenRegistryCurrencyData> both = service.getTokenMetadataBatch(Set.of(A, B));

    verify(tokenQueryService, times(1)).queryMetadataBatch(Set.of(B));
    assertThat(both).containsEntry(A, a).containsEntry(B, b);
  }

}
