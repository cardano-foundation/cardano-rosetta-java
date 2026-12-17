package org.cardanofoundation.rosetta.api.account.service.aggregate;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.cardanofoundation.rosetta.api.account.service.aggregate.BalanceAggregateCheck.Mismatch;
import org.cardanofoundation.rosetta.api.account.service.aggregate.BalanceAggregateCheck.Result;
import org.cardanofoundation.rosetta.api.account.service.aggregate.BalanceAggregateState.Status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BalanceAggregateVerifierTest {

  private static final Instant NOW = Instant.parse("2026-12-17T12:00:00Z");
  private static final Result CLEAN = new Result(100L, 20, List.of());
  private static final Result MISMATCH = new Result(100L, 20, List.of(new Mismatch("addr_test1x", 100L,
      Map.of("lovelace", BigInteger.TWO), Map.of("lovelace", BigInteger.ONE))));

  @Mock
  private BalanceAggregateCheck check;

  private BalanceAggregateState state;
  private SimpleMeterRegistry meterRegistry;
  private BalanceAggregateVerifier verifier;

  @BeforeEach
  void setUp() {
    state = new BalanceAggregateState();
    meterRegistry = new SimpleMeterRegistry();
    verifier = new BalanceAggregateVerifier(check, state, meterRegistry, Clock.fixed(NOW, ZoneOffset.UTC),
        Duration.ofHours(1), 50, 50);
  }

  private double stateGauge() {
    return meterRegistry.get("rosetta.balance.aggregate.state").gauge().value();
  }

  @Test
  void theTableIsNotUsedBeforeTheFirstCheck() {
    assertThat(state.isUsable()).isFalse();
    assertThat(stateGauge()).isZero();
  }

  @Test
  void aCleanCheckLetsTheApiUseTheTable() {
    when(check.check(50, 50)).thenReturn(CLEAN);

    verifier.verifyIfDue();

    assertThat(state.isUsable()).isTrue();
    assertThat(state.snapshot().lastCheck()).isEqualTo(NOW);
    assertThat(stateGauge()).isEqualTo(1);
  }

  @Test
  void aMismatchDisablesTheTableForGood() {
    when(check.check(50, 50)).thenReturn(CLEAN, MISMATCH);
    verifier.verify(NOW);

    verifier.verify(NOW.plus(Duration.ofHours(2)));
    verifier.verifyIfDue();

    assertThat(state.isUsable()).isFalse();
    assertThat(state.snapshot().status()).isEqualTo(Status.DISABLED);
    assertThat(state.snapshot().reason()).contains("1 of 20").contains("addr_test1x");
    assertThat(stateGauge()).isEqualTo(-1);
    assertThat(meterRegistry.get("rosetta.balance.aggregate.mismatches").counter().count()).isEqualTo(1);
    verify(check, times(2)).check(50, 50); // not checked again once disabled
  }

  @Test
  void anInconclusiveCheckKeepsTheTableUnused() {
    when(check.check(50, 50)).thenReturn(new Result(null, 0, List.of()));

    verifier.verifyIfDue();

    assertThat(state.isUsable()).isFalse();
    assertThat(state.snapshot().status()).isEqualTo(Status.NOT_VERIFIED);
    assertThat(state.snapshot().reason()).contains("not processed any block");
  }

  @Test
  void aFailingCheckKeepsTheTableUnused() {
    when(check.check(50, 50)).thenThrow(new IllegalStateException("db down"));

    verifier.verifyIfDue();

    assertThat(state.isUsable()).isFalse();
    assertThat(state.snapshot().reason()).contains("db down");
  }

  @Test
  void aVerifiedTableIsCheckedAgainOnlyAfterTheInterval() {
    when(check.check(50, 50)).thenReturn(CLEAN);
    verifier.verify(NOW.minus(Duration.ofMinutes(30)));

    verifier.verifyIfDue(); // 30 minutes later: not due

    verify(check, times(1)).check(50, 50);
    verifier.verify(NOW.plus(Duration.ofHours(1)));
    verify(check, times(2)).check(50, 50);
  }

  @Test
  void aDisabledTableIsNotChecked() {
    state.disable(NOW, "test");

    verifier.verifyIfDue();

    verify(check, never()).check(50, 50);
  }

}
