package io.reliefmesh.hub.core;

import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;

/** How a hub reaches a neighbour hub: the same pull that devices use. */
@FunctionalInterface
public interface PeerLink {

    /** Asks the neighbour for the records that changed after the request's cursor. */
    PullResponse pull(PullRequest request);
}
