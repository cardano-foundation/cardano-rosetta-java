package org.cardanofoundation.rosetta.api.network.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.cardanofoundation.rosetta.api.network.model.BootstrapPeer;
import org.cardanofoundation.rosetta.api.network.model.TopologyConfig;
import org.cardanofoundation.rosetta.client.YaciHttpGateway;
import org.cardanofoundation.rosetta.client.model.domain.DiscoveredPeer;
import org.cardanofoundation.rosetta.common.exception.ExceptionFactory;
import org.cardanofoundation.rosetta.common.util.FileUtils;
import org.openapitools.client.model.Peer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
@RequiredArgsConstructor
public class TopologyConfigServiceImpl implements TopologyConfigService {

  private final YaciHttpGateway yaciHttpGateway;
  private final PeerSnapshotService peerSnapshotService;

  @Value("${cardano.rosetta.TOPOLOGY_FILEPATH}")
  private String topologyFilepath;

  private List<Peer> cachedPeers;

  /** Discovered peers change only when the indexer's discovery job runs: ask it at most once a minute. */
  private static final long DISCOVERED_PEERS_TTL_NANOS = TimeUnit.SECONDS.toNanos(60);

  private volatile List<Peer> discoveredPeersCache = List.of();
  private volatile long discoveredPeersFetchedAt;
  private volatile boolean discoveredPeersFetched;

  @PostConstruct
  public void init() {
    TopologyConfig topologyConfig = loadTopologyConfig();
    cachedPeers = getPeerFromConfig(topologyConfig);
    log.info("Peer loaded from topology config json, cachedPeers_size:" + cachedPeers.size());
  }

  @Override
  public List<Peer> getPeers() {
    List<Peer> discoveredPeers = getDiscoveredPeersCached();

    if (discoveredPeers.isEmpty()) {
      return getStaticPeers();
    }

    return discoveredPeers;
  }

  @Override
  public List<Peer> getStaticPeers() {
    return cachedPeers;
  }

  public List<Peer> getPeerFromConfig(TopologyConfig topologyConfig) {
    log.info("[getPeersFromConfig] Looking for peers from topology configuration");

    if (topologyConfig == null) {
      log.warn("Topology config is null");
      return new ArrayList<>();
    }

    // For Genesis mode (Cardano Node 10.5.1+), try peer snapshot first
    String peerSnapshotFile = topologyConfig.getPeerSnapshotFile();
    if (peerSnapshotFile != null && !peerSnapshotFile.isEmpty()) {
      log.info("[getPeersFromConfig] Peer snapshot file configured: {}", peerSnapshotFile);
      String baseDirectory = Paths.get(topologyFilepath).getParent().toString();
      List<Peer> peersFromSnapshot = peerSnapshotService.loadPeersFromSnapshot(peerSnapshotFile, baseDirectory);
      if (!peersFromSnapshot.isEmpty()) {
        log.info("[getPeersFromConfig] Loaded {} peers from peer snapshot", peersFromSnapshot.size());
        return peersFromSnapshot;
      }
      log.warn("[getPeersFromConfig] Failed to load peers from snapshot, falling back to bootstrap peers");
    }

    // Fallback to bootstrap peers for backward compatibility
    List<BootstrapPeer> bootstrapPeers = topologyConfig.getBootstrapPeers();

    if (bootstrapPeers == null || bootstrapPeers.isEmpty()) {
      log.warn("No bootstrap peers or peer snapshot found in topology config");
      return new ArrayList<>();
    }

    log.debug("[getPeersFromConfig] Found {} bootstrap peers", bootstrapPeers.size());

    return bootstrapPeers.stream()
        .map(this::mapBootstrapPeerToPeer)
        .toList();
  }

  private Peer mapBootstrapPeerToPeer(BootstrapPeer bootstrapPeer) {
    String peerAddress = bootstrapPeer.getAddress();
    peerAddress = "%s:%d".formatted(peerAddress, bootstrapPeer.getPort());

    return new Peer(peerAddress, Map.of("type", "IPv4"));
  }

  private List<Peer> getDiscoveredPeersCached() {
    long now = System.nanoTime();
    if (!discoveredPeersFetched || now - discoveredPeersFetchedAt > DISCOVERED_PEERS_TTL_NANOS) {
      discoveredPeersCache = getDiscoveredPeers();
      discoveredPeersFetchedAt = now;
      discoveredPeersFetched = true;
    }

    return discoveredPeersCache;
  }

  @Override
  public List<Peer> getDiscoveredPeers() {
    log.debug("[getDiscoveredPeers] Fetching discovered peers from yaci-indexer");

    try {
      List<DiscoveredPeer> discoveredPeers = yaciHttpGateway.getDiscoveredPeers();
      log.debug("[getDiscoveredPeers] Found {} discovered peers", discoveredPeers.size());
      
      return discoveredPeers.stream()
              .map(this::mapDiscoveredPeerToPeer)
              .toList();

    } catch (Exception e) {
      log.warn("[getDiscoveredPeers] Failed to fetch discovered peers!", e);

      return List.of();
    }
  }

  private Peer mapDiscoveredPeerToPeer(DiscoveredPeer discoveredPeer) {
    String peerAddress = discoveredPeer.getAddress();
    peerAddress = "%s:%d".formatted(peerAddress, discoveredPeer.getPort());

    String peerType = discoveredPeer.getType();

    return new Peer(peerAddress, Map.of("type", peerType));
  }

  private TopologyConfig loadTopologyConfig() {
    try {
      ObjectMapper mapper = new ObjectMapper();
      String content = FileUtils.fileReader(topologyFilepath);
      return mapper.readValue(content, TopologyConfig.class);
    } catch (IOException e) {
      throw ExceptionFactory.configNotFoundException(topologyFilepath);
    }
  }

}