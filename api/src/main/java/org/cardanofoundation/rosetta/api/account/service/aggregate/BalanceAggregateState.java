package org.cardanofoundation.rosetta.api.account.service.aggregate;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;

import org.springframework.stereotype.Component;

/**
 * Whether {@code /account/balance} may read yaci-store's {@code address_balance_current}
 * ({@code BALANCE_AGGREGATE_ENABLED}). It starts {@link Status#NOT_VERIFIED}: the table is only used after a check
 * against the unspent outputs came out clean, and once a check finds a mismatch it is {@link Status#DISABLED} until
 * the API restarts (a restart checks again before using the table).
 */
@Component
public class BalanceAggregateState {

  public enum Status { NOT_VERIFIED, VERIFIED, DISABLED }

  public record Snapshot(Status status, @Nullable Instant lastCheck, @Nullable String reason) {
  }

  private final AtomicReference<Snapshot> state =
      new AtomicReference<>(new Snapshot(Status.NOT_VERIFIED, null, null));

  public boolean isUsable() {
    return state.get().status() == Status.VERIFIED;
  }

  public Snapshot snapshot() {
    return state.get();
  }

  /** A clean check: the table may be used, unless it was disabled before. */
  public void markVerified(Instant checkedAt) {
    state.updateAndGet(s -> s.status() == Status.DISABLED ? s : new Snapshot(Status.VERIFIED, checkedAt, null));
  }

  /** A check that could not compare anything (the module is still syncing, no servable address in the sample). */
  public void markInconclusive(Instant checkedAt, String reason) {
    state.updateAndGet(s -> s.status() == Status.DISABLED ? s : new Snapshot(s.status(), checkedAt, reason));
  }

  public void disable(Instant checkedAt, String reason) {
    state.set(new Snapshot(Status.DISABLED, checkedAt, reason));
  }

}
