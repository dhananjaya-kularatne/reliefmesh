package io.reliefmesh.raft;

import java.util.Optional;

/** What a node must not forget when it restarts: its term and whom it voted for in it. */
public interface RaftStore {

    /** Returns the latest term this node has seen, 0 at first. */
    long term();

    /** Returns whom this node voted for in the current term, if anyone. */
    Optional<String> votedFor();

    /** Saves the term and vote together. It must be durable before this returns. */
    void save(long term, Optional<String> votedFor);
}
