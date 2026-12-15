package org.cardanofoundation.rosetta.api.mempool.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.bloxbean.cardano.client.common.model.Network;
import com.bloxbean.cardano.yaci.helper.LocalClientProvider;

import org.cardanofoundation.rosetta.api.mempool.model.MempoolSnapshot;
import org.cardanofoundation.rosetta.api.network.service.NetworkService;

/**
 * Polls the node's mempool over the node-to-client local-tx-monitor mini-protocol (yaci
 * {@code LocalTxMonitorClient}) and keeps the latest snapshot in memory.
 *
 * <p>One poller thread owns the connection: the yaci client is stateful and not thread-safe. A failed poll drops
 * the connection, which is re-opened on the next poll; the last good snapshot is kept meanwhile.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "cardano.rosetta.MEMPOOL_ENABLED", havingValue = "true")
public class MempoolMonitor {

  private final NetworkService networkService;

  @Value("${cardano.rosetta.CARDANO_NODE_SOCKET_PATH}")
  private String nodeSocketPath;

  @Value("${cardano.rosetta.DEVKIT_ENABLED}")
  private boolean devkitEnabled;

  @Value("${cardano.rosetta.DEVKIT_URL}")
  private String devkitHost;

  @Value("${cardano.rosetta.DEVKIT_PORT}")
  private int devkitPort;

  @Value("${cardano.rosetta.MEMPOOL_POLL_TIMEOUT_MS:10000}")
  private long pollTimeoutMs;

  @Nullable
  private LocalClientProvider localClientProvider;

  private volatile MempoolSnapshot snapshot = MempoolSnapshot.EMPTY;

  public MempoolSnapshot snapshot() {
    return snapshot;
  }

  @Scheduled(fixedDelayString = "${cardano.rosetta.MEMPOOL_POLL_INTERVAL_MS:1000}")
  void poll() {
    try {
      List<byte[]> transactions = connect().getTxMonitorClient()
          .acquireAndGetMempoolTransactionsAsMono()
          .block(Duration.ofMillis(pollTimeoutMs));
      snapshot = toSnapshot(transactions == null ? List.of() : transactions, Instant.now());
    } catch (RuntimeException e) {
      log.warn("[mempool] Could not read the node's mempool, keeping the snapshot from {}: {}",
          snapshot.fetchedAt(), e.getMessage());
      disconnect();
    }
  }

  static MempoolSnapshot toSnapshot(List<byte[]> transactions, Instant fetchedAt) {
    Map<String, byte[]> byHash = new LinkedHashMap<>();
    transactions.forEach(tx -> byHash.put(MempoolTransactionDecoder.txHash(tx), tx));
    return new MempoolSnapshot(Collections.unmodifiableMap(byHash), fetchedAt);
  }

  private LocalClientProvider connect() {
    if (localClientProvider == null) {
      Network network = networkService.getSupportedNetwork();
      localClientProvider = devkitEnabled
          ? new LocalClientProvider(devkitHost, devkitPort, network.getProtocolMagic())
          : new LocalClientProvider(nodeSocketPath, network.getProtocolMagic());
      localClientProvider.start();
    }
    return localClientProvider;
  }

  @PreDestroy
  void disconnect() {
    if (localClientProvider != null) {
      try {
        localClientProvider.shutdown();
      } catch (RuntimeException e) {
        log.debug("[mempool] Error while closing the local client connection", e);
      }
      localClientProvider = null;
    }
  }

}
