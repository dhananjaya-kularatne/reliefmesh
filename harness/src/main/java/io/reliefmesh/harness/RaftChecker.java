package io.reliefmesh.harness;

import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.raft.Entry;
import io.reliefmesh.raft.RaftStore;
import io.reliefmesh.raft.Role;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Judges a Raft run after every tick: at most one leader per term, terms never go back, a
 * committed entry never changes, every member applies the same commands in the same order, and a
 * new leader holds everything committed before its term.
 */
public final class RaftChecker {

    private final RaftCluster cluster;
    private final PhysicalClock time;
    private final Map<Long, String> leaders = new HashMap<>();
    private final Map<String, Long> terms = new HashMap<>();
    // Every entry known to be committed, and how far each member's log was found to agree with it.
    private final List<Entry> committed = new ArrayList<>();
    private final List<String> commands = new ArrayList<>();
    private final Map<String, Long> agreed = new HashMap<>();

    public RaftChecker(RaftCluster cluster, PhysicalClock time) {
        this.cluster = Objects.requireNonNull(cluster, "cluster");
        this.time = Objects.requireNonNull(time, "time");
    }

    /** Checks what must hold at every moment, including on members that are down. */
    public void afterTick() {
        for (RaftMember member : cluster.members()) {
            termNeverGoesBack(member);
            committedEntriesStay(member);
            if (member.isUp()) {
                learnCommitted(member);
                appliedInOrder(member);
                if (member.node().role() == Role.LEADER) {
                    oneLeaderPerTerm(member);
                }
            }
        }
    }

    /** Returns every leader seen so far, by term. */
    public Map<Long, String> leaders() {
        return Map.copyOf(leaders);
    }

    /** Returns every command known to be committed, in log order. */
    public List<String> committedCommands() {
        return List.copyOf(commands);
    }

    private void termNeverGoesBack(RaftMember member) {
        long term = member.savedTerm();
        long before = terms.getOrDefault(member.id(), 0L);
        if (term < before) {
            fail(member.id() + " went back from term " + before + " to " + term);
        }
        terms.put(member.id(), term);
    }

    // Logs that agree at an entry agree before it, so checking the last agreed one is enough.
    private void committedEntriesStay(RaftMember member) {
        long index = agreed.getOrDefault(member.id(), 0L);
        RaftStore store = member.store();
        if (index > 0 && (store.lastIndex() < index || store.termAt(index) != committed.get((int) index - 1).term())) {
            fail(member.id() + " lost committed entry " + index);
        }
    }

    private void learnCommitted(RaftMember member) {
        long from = agreed.getOrDefault(member.id(), 0L) + 1;
        long to = member.node().commitIndex();
        if (to > member.store().lastIndex()) {
            fail(member.id() + " committed up to " + to + " but its log ends at " + member.store().lastIndex());
        }
        if (to < from) {
            return;
        }
        for (Entry entry : member.store().entries(from, (int) (to - from + 1))) {
            int at = (int) entry.index() - 1;
            if (at < committed.size()) {
                if (!committed.get(at).equals(entry)) {
                    fail(member.id() + " committed " + entry + " where " + committed.get(at) + " was committed");
                }
            } else {
                committed.add(entry);
                if (!entry.isMarker()) {
                    commands.add(entry.command());
                }
            }
        }
        agreed.put(member.id(), to);
    }

    private void appliedInOrder(RaftMember member) {
        List<String> applied = member.applied();
        if (applied.size() > commands.size() || !commands.subList(0, applied.size()).equals(applied)) {
            fail(member.id() + " applied " + applied + " but the committed commands are " + commands);
        }
    }

    private void oneLeaderPerTerm(RaftMember member) {
        long term = member.node().term();
        String other = leaders.putIfAbsent(term, member.id());
        if (other != null && !other.equals(member.id())) {
            fail(other + " and " + member.id() + " both led term " + term);
        }
        if (other == null) {
            holdsEarlierCommits(member, term);
        }
    }

    // Entries committed in this term may be newer than the leader, so only earlier terms count.
    private void holdsEarlierCommits(RaftMember member, long term) {
        List<Entry> log = member.log();
        for (Entry entry : committed) {
            if (entry.term() >= term) {
                return;
            }
            int at = (int) entry.index() - 1;
            if (at >= log.size() || !log.get(at).equals(entry)) {
                fail(member.id() + " leads term " + term + " without committed entry " + entry);
            }
        }
    }

    private void fail(String message) {
        throw new InvariantViolation("at " + time.currentTimeMillis() + ": " + message);
    }
}
