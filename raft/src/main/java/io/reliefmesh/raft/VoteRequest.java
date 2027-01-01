package io.reliefmesh.raft;

import java.util.Objects;

/** A candidate asking for a vote in {@code term}. */
public record VoteRequest(long term, String candidate) implements Request {

    public VoteRequest {
        Objects.requireNonNull(candidate, "candidate");
    }
}
