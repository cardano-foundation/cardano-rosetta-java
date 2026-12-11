package org.cardanofoundation.rosetta.api.mempool.model;

import java.time.Instant;
import java.util.Map;

import javax.annotation.Nullable;

/**
 * One snapshot of the node's mempool, as acquired through the local-tx-monitor mini-protocol.
 *
 * @param transactions raw transaction CBOR by transaction hash, in mempool order; unmodifiable
 * @param fetchedAt when the snapshot was taken, or null for the empty snapshot before the first poll
 */
public record MempoolSnapshot(Map<String, byte[]> transactions, @Nullable Instant fetchedAt) {

  public static final MempoolSnapshot EMPTY = new MempoolSnapshot(Map.of(), null);

}
