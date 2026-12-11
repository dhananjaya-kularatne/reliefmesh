package io.reliefmesh.sdk;

import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import java.util.ArrayList;
import java.util.List;

/** Connects a device straight to a hub, with no network, and records the requests sent. */
final class DirectTransport implements SyncTransport {

    private final Hub hub;
    final List<PushRequest> pushes = new ArrayList<>();
    final List<PullRequest> pulls = new ArrayList<>();

    DirectTransport(Hub hub) {
        this.hub = hub;
    }

    @Override
    public PushResponse push(PushRequest request) {
        pushes.add(request);
        return hub.push(request);
    }

    @Override
    public PullResponse pull(PullRequest request) {
        pulls.add(request);
        return hub.pull(request);
    }
}
