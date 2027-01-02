package io.reliefmesh.raft;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Keeps everything in memory, for tests that keep the store across a restart. */
public final class InMemoryRaftStore implements RaftStore {

    private final List<Entry> log = new ArrayList<>();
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

    @Override
    public long lastIndex() {
        return log.size();
    }

    @Override
    public long termAt(long index) {
        if (index == 0) {
            return 0;
        }
        requireInLog(index);
        return log.get((int) index - 1).term();
    }

    @Override
    public List<Entry> entries(long from, int max) {
        if (from < 1 || from > log.size() + 1) {
            throw new IllegalArgumentException("no entries from " + from + " in a log of " + log.size());
        }
        int start = (int) from - 1;
        return List.copyOf(log.subList(start, Math.min(log.size(), start + max)));
    }

    @Override
    public void append(List<Entry> entries) {
        for (Entry entry : entries) {
            if (entry.index() != log.size() + 1) {
                throw new IllegalArgumentException("entry " + entry.index() + " does not follow " + log.size());
            }
            log.add(entry);
        }
    }

    @Override
    public void truncateFrom(long index) {
        requireInLog(index);
        log.subList((int) index - 1, log.size()).clear();
    }

    private void requireInLog(long index) {
        if (index < 1 || index > log.size()) {
            throw new IllegalArgumentException("no entry " + index + " in a log of " + log.size());
        }
    }
}
