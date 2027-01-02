package io.reliefmesh.raft;

import java.util.Objects;

/**
 * One command in the log, at {@code index}, added by the leader of {@code term}. An empty command
 * is the marker a new leader adds; it changes nothing when applied.
 */
public record Entry(long index, long term, String command) {

    public Entry {
        if (index < 1) {
            throw new IllegalArgumentException("index must be at least 1: " + index);
        }
        if (term < 1) {
            throw new IllegalArgumentException("term must be at least 1: " + term);
        }
        Objects.requireNonNull(command, "command");
    }

    /** Returns whether this is a new leader's marker rather than a command. */
    public boolean isMarker() {
        return command.isEmpty();
    }
}
