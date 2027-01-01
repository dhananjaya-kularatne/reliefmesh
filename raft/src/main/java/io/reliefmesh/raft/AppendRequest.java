package io.reliefmesh.raft;

import java.util.Objects;

/** A leader's heartbeat, telling followers it is still there. */
public record AppendRequest(long term, String leader) implements Request {

    public AppendRequest {
        Objects.requireNonNull(leader, "leader");
    }
}
