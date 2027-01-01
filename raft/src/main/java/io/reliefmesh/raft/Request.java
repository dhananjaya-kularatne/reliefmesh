package io.reliefmesh.raft;

/** A message one node sends another and expects an answer to. */
public sealed interface Request permits VoteRequest, AppendRequest {

    /** Returns the sender's term. */
    long term();
}
