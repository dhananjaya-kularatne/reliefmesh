package io.reliefmesh.raft;

import java.util.Objects;

/** Whether {@code voter} gave its vote for the term it answered with. */
public record VoteResponse(long term, String voter, boolean granted) implements Response {

    public VoteResponse {
        Objects.requireNonNull(voter, "voter");
    }
}
