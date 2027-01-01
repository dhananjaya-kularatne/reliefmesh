package io.reliefmesh.raft;

import java.util.Objects;

/** Whether {@code follower} accepted the leader's request. */
public record AppendResponse(long term, String follower, boolean success) implements Response {

    public AppendResponse {
        Objects.requireNonNull(follower, "follower");
    }
}
