package io.reliefmesh.raft;

import java.util.List;
import java.util.Optional;

/**
 * What a node must not forget when it restarts: its term, whom it voted for in it, and its log.
 * Every change must be durable before the method returns.
 */
public interface RaftStore {

    /** Returns the latest term this node has seen, 0 at first. */
    long term();

    /** Returns whom this node voted for in the current term, if anyone. */
    Optional<String> votedFor();

    /** Saves the term and vote together. */
    void save(long term, Optional<String> votedFor);

    /** Returns the index of the last entry, 0 if the log is empty. */
    long lastIndex();

    /** Returns the term of the entry at {@code index}, 0 for index 0. */
    long termAt(long index);

    /** Returns up to {@code max} entries, starting at {@code from}. */
    List<Entry> entries(long from, int max);

    /** Adds entries to the end of the log. The first must follow the current last entry. */
    void append(List<Entry> entries);

    /** Removes the entry at {@code index} and every one after it. */
    void truncateFrom(long index);
}
