package io.reliefmesh.raft;

import java.util.Objects;

/** A candidate asking for a vote in {@code term}, with the index and term of its last entry. */
public record VoteRequest(long term, String candidate, long lastIndex, long lastTerm) implements Request {

    public VoteRequest {
        Objects.requireNonNull(candidate, "candidate");
    }
}
