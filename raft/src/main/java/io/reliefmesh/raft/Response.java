package io.reliefmesh.raft;

/** The answer to a {@link Request}. */
public sealed interface Response permits VoteResponse, AppendResponse {

    /** Returns the term of the node that answered. */
    long term();
}
