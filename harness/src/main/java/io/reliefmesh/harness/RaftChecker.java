package io.reliefmesh.harness;

import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.raft.Role;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Judges a Raft run after every tick: one leader per term at most, and terms never go back. */
public final class RaftChecker {

    private final RaftCluster cluster;
    private final PhysicalClock time;
    private final Map<Long, String> leaders = new HashMap<>();
    private final Map<String, Long> terms = new HashMap<>();

    public RaftChecker(RaftCluster cluster, PhysicalClock time) {
        this.cluster = Objects.requireNonNull(cluster, "cluster");
        this.time = Objects.requireNonNull(time, "time");
    }

    /** Checks what must hold at every moment, including on members that are down. */
    public void afterTick() {
        for (RaftMember member : cluster.members()) {
            long term = member.savedTerm();
            long before = terms.getOrDefault(member.id(), 0L);
            if (term < before) {
                fail(member.id() + " went back from term " + before + " to " + term);
            }
            terms.put(member.id(), term);
            if (member.isUp() && member.node().role() == Role.LEADER) {
                String other = leaders.putIfAbsent(member.node().term(), member.id());
                if (other != null && !other.equals(member.id())) {
                    fail(other + " and " + member.id() + " both led term " + member.node().term());
                }
            }
        }
    }

    /** Returns every leader seen so far, by term. */
    public Map<Long, String> leaders() {
        return Map.copyOf(leaders);
    }

    private void fail(String message) {
        throw new InvariantViolation("at " + time.currentTimeMillis() + ": " + message);
    }
}
