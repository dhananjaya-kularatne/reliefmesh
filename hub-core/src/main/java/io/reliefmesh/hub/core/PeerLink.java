package io.reliefmesh.hub.core;

import io.reliefmesh.sync.HubKnowledge;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import java.util.Objects;
import java.util.Optional;

/** How a hub reaches a neighbour hub: the same pull that devices use. */
@FunctionalInterface
public interface PeerLink {

    /** Asks the neighbour for the records that changed after the request's cursor. */
    PullResponse pull(PullRequest request);

    /** Asks the neighbour what it knows each hub holds; empty if the link cannot tell. */
    default Optional<HubKnowledge> knowledge() {
        return Optional.empty();
    }

    /** Returns a link to {@code hub} in the same process, whose neighbours are {@code peers}. */
    static PeerLink to(Hub hub, PeerSync peers) {
        Objects.requireNonNull(hub, "hub");
        Objects.requireNonNull(peers, "peers");
        return new PeerLink() {
            @Override
            public PullResponse pull(PullRequest request) {
                return hub.pull(request);
            }

            @Override
            public Optional<HubKnowledge> knowledge() {
                return Optional.of(peers.knowledge());
            }
        };
    }
}
