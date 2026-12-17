package org.cardanofoundation.rosetta.client;

import org.cardanofoundation.rosetta.client.model.domain.DiscoveredPeer;

import java.util.List;

public interface YaciHttpGateway {

    List<DiscoveredPeer> getDiscoveredPeers();

}
