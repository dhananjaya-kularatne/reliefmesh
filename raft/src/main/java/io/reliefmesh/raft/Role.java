package io.reliefmesh.raft;

/** What a node is doing in its current term. */
public enum Role {
    FOLLOWER,
    CANDIDATE,
    LEADER
}
