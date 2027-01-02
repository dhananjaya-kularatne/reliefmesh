package io.reliefmesh.raft;

import java.util.Objects;

/**
 * Whether {@code follower} took the entries. On success {@code index} is its last entry that
 * matches the leader's; otherwise it is the latest index where the two logs may still match.
 */
public record AppendResponse(long term, String follower, boolean success, long index) implements Response {

    public AppendResponse {
        Objects.requireNonNull(follower, "follower");
    }
}
