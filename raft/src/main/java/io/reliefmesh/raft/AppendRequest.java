package io.reliefmesh.raft;

import java.util.List;
import java.util.Objects;

/**
 * A leader's entries for a follower, following the entry at {@code previousIndex} with
 * {@code previousTerm}. With no entries it is a heartbeat. It also says how far the leader has
 * committed.
 */
public record AppendRequest(long term, String leader, long previousIndex, long previousTerm, List<Entry> entries,
        long leaderCommit) implements Request {

    public AppendRequest {
        Objects.requireNonNull(leader, "leader");
        entries = List.copyOf(entries);
    }
}
