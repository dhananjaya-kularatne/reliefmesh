package io.reliefmesh.raft;

import java.util.Objects;
import java.util.Optional;

/** Keeps the term and vote in memory, for tests that keep the store across a restart. */
public final class InMemoryRaftStore implements RaftStore {

    private long term;
    private Optional<String> votedFor = Optional.empty();

    @Override
    public long term() {
        return term;
    }

    @Override
    public Optional<String> votedFor() {
        return votedFor;
    }

    @Override
    public void save(long term, Optional<String> votedFor) {
        Objects.requireNonNull(votedFor, "votedFor");
        if (term < this.term) {
            throw new IllegalArgumentException("term went back from " + this.term + " to " + term);
        }
        this.term = term;
        this.votedFor = votedFor;
    }
}
