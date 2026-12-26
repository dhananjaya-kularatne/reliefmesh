package io.reliefmesh.hub;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The hub's settings. {@code id} names its sequence of changes, so it must be unique and never
 * change. {@code peers} are the neighbour hubs it pulls from every {@code peerSyncInterval}.
 * {@code region} lists every hub that shares records with this one; tombstones are removed only
 * when it is set.
 */
@ConfigurationProperties("reliefmesh.hub")
public record HubProperties(String id, List<Peer> peers, Duration peerSyncInterval, List<String> region) {

    /** A neighbour hub: its ID, and the address of its gRPC port, such as hub-kandy:9090. */
    public record Peer(String id, String address) {

        public Peer {
            if (id == null || id.isBlank() || address == null || address.isBlank()) {
                throw new IllegalArgumentException(
                        "every peer needs an id and an address: " + id + " at " + address);
            }
        }
    }

    public HubProperties {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException(
                    "reliefmesh.hub.id is not set; give every hub its own ID, for example RELIEFMESH_HUB_ID=hub-colombo");
        }
        peers = peers == null ? List.of() : List.copyOf(peers);
        peerSyncInterval = peerSyncInterval == null ? Duration.ofSeconds(30) : peerSyncInterval;
        if (!peerSyncInterval.isPositive()) {
            throw new IllegalArgumentException(
                    "reliefmesh.hub.peer-sync-interval must be positive: " + peerSyncInterval);
        }
        Set<String> seen = new HashSet<>();
        for (Peer peer : peers) {
            if (peer.id().equals(id)) {
                throw new IllegalArgumentException("hub " + id + " cannot be its own peer");
            }
            if (!seen.add(peer.id())) {
                throw new IllegalArgumentException("peer " + peer.id() + " is listed twice");
            }
        }
        region = region == null ? List.of() : List.copyOf(region);
        if (!region.isEmpty()) {
            requireRegion(id, peers, region);
        }
    }

    // A hub left out would never be waited for, so its tombstones could go before it had them.
    private static void requireRegion(String id, List<Peer> peers, List<String> region) {
        if (new HashSet<>(region).size() != region.size()) {
            throw new IllegalArgumentException("reliefmesh.hub.region lists a hub twice: " + region);
        }
        if (!region.contains(id)) {
            throw new IllegalArgumentException("reliefmesh.hub.region must include this hub, " + id);
        }
        for (Peer peer : peers) {
            if (!region.contains(peer.id())) {
                throw new IllegalArgumentException("reliefmesh.hub.region must include the peer " + peer.id());
            }
        }
    }
}
