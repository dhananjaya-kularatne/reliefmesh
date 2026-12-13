package io.reliefmesh.sdk;

import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;

/**
 * How a device reaches a hub. Calls may fail at any point; the device retries with a smaller batch
 * or at its next sync.
 */
public interface SyncTransport {

    /** Sends changes to the hub and returns its answer once they are stored. */
    PushResponse push(PushRequest request);

    /** Asks the hub for the records that changed after the request's cursor. */
    PullResponse pull(PullRequest request);
}
