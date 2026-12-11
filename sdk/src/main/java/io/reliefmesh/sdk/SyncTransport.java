package io.reliefmesh.sdk;

import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;

/**
 * How a device reaches a hub. Behind an interface so a real device uses the network, while
 * tests and the simulator connect devices straight to a hub, or through a connection that
 * fails on purpose.
 *
 * <p>Both calls may fail with any runtime exception, at any point: before the hub received
 * the request, or after it handled it but before the answer arrived. A device cannot tell
 * the two apart, so it treats every failure the same way: it keeps its changes and tries
 * again at its next sync. That is safe because pushing a change twice and pulling twice
 * change nothing.
 */
public interface SyncTransport {

    /** Sends changes to the hub and returns its answer once they are stored. */
    PushResponse push(PushRequest request);

    /** Asks the hub for the records that changed after the request's cursor. */
    PullResponse pull(PullRequest request);
}
