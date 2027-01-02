package io.reliefmesh.raft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;

/**
 * One member of a Raft cluster. It has no threads or network of its own: call {@link #tick()} at
 * a steady rate, pass in requests and answers, and send what {@link #takeOutgoing()} returns.
 * Not thread-safe.
 */
public final class RaftNode {

    /** The most entries one request carries, so a follower far behind catches up in steps. */
    public static final int MAX_ENTRIES_PER_APPEND = 100;

    private final String id;
    private final List<String> peers;
    private final RaftConfig config;
    private final RaftStore store;
    private final Random random;
    private final List<Outgoing> outgoing = new ArrayList<>();
    private final Set<String> votes = new HashSet<>();
    // For each follower, the next entry to send it and the last one known to match.
    private final Map<String, Long> nextIndex = new HashMap<>();
    private final Map<String, Long> matchIndex = new HashMap<>();
    private Role role = Role.FOLLOWER;
    private String leader;
    private int elapsed;
    private int timeout;
    private long commitIndex;
    private long taken;

    public RaftNode(String id, Set<String> members, RaftConfig config, RaftStore store, Random random) {
        this.id = Objects.requireNonNull(id, "id");
        if (!members.contains(id)) {
            throw new IllegalArgumentException("members must include " + id + ": " + members);
        }
        this.peers = members.stream().filter(member -> !member.equals(id)).sorted().toList();
        this.config = Objects.requireNonNull(config, "config");
        this.store = Objects.requireNonNull(store, "store");
        this.random = Objects.requireNonNull(random, "random");
        resetTimer();
    }

    /** Moves time on one tick: a follower may start an election, a leader may send heartbeats. */
    public void tick() {
        elapsed++;
        if (role == Role.LEADER) {
            if (elapsed >= config.heartbeatTicks()) {
                elapsed = 0;
                peers.forEach(this::sendAppend);
            }
        } else if (elapsed >= timeout) {
            startElection();
        }
    }

    /**
     * Adds {@code command} to the log if this node leads, and returns its index. It is applied
     * only once committed, and may be lost if this node stops leading first.
     */
    public OptionalLong propose(String command) {
        if (Objects.requireNonNull(command, "command").isEmpty()) {
            throw new IllegalArgumentException("command must not be empty");
        }
        if (role != Role.LEADER) {
            return OptionalLong.empty();
        }
        long index = appendOwn(command);
        peers.forEach(this::sendAppend);
        return OptionalLong.of(index);
    }

    /** Answers a request from another node. */
    public Response handle(Request request) {
        return switch (request) {
            case VoteRequest vote -> handleVote(vote);
            case AppendRequest append -> handleAppend(append);
        };
    }

    /** Takes in the answer to a request this node sent. */
    public void receive(Response response) {
        if (response.term() > term()) {
            stepDown(response.term());
            return;
        }
        switch (response) {
            case VoteResponse vote -> {
                if (role == Role.CANDIDATE && vote.term() == term() && vote.granted()) {
                    votes.add(vote.voter());
                    if (hasMajority(votes.size())) {
                        becomeLeader();
                    }
                }
            }
            case AppendResponse append -> {
                if (role == Role.LEADER && append.term() == term()) {
                    afterAppend(append);
                }
            }
        }
    }

    /** Returns the requests to send since the last call, and forgets them. */
    public List<Outgoing> takeOutgoing() {
        List<Outgoing> sent = List.copyOf(outgoing);
        outgoing.clear();
        return sent;
    }

    /**
     * Returns the commands committed since the last call, in log order, to apply. After a restart
     * they start again from the first, once this node learns how far the log is committed.
     */
    public List<Entry> takeCommitted() {
        List<Entry> committed = new ArrayList<>();
        while (taken < commitIndex) {
            List<Entry> batch = store.entries(taken + 1, (int) Math.min(MAX_ENTRIES_PER_APPEND, commitIndex - taken));
            batch.stream().filter(entry -> !entry.isMarker()).forEach(committed::add);
            taken += batch.size();
        }
        return committed;
    }

    public String id() {
        return id;
    }

    public Role role() {
        return role;
    }

    public long term() {
        return store.term();
    }

    /** Returns the leader of the current term, if this node knows it. */
    public Optional<String> leader() {
        return Optional.ofNullable(leader);
    }

    /** Returns the index up to which this node knows the log is committed. */
    public long commitIndex() {
        return commitIndex;
    }

    private void startElection() {
        store.save(term() + 1, Optional.of(id));
        role = Role.CANDIDATE;
        leader = null;
        votes.clear();
        votes.add(id);
        resetTimer();
        if (hasMajority(votes.size())) {
            becomeLeader();
            return;
        }
        long lastIndex = store.lastIndex();
        for (String peer : peers) {
            outgoing.add(new Outgoing(peer, new VoteRequest(term(), id, lastIndex, store.termAt(lastIndex))));
        }
    }

    private VoteResponse handleVote(VoteRequest request) {
        if (request.term() > term()) {
            stepDown(request.term());
        }
        boolean grant = request.term() == term()
                && store.votedFor().map(request.candidate()::equals).orElse(true)
                && upToDate(request.lastIndex(), request.lastTerm());
        if (grant) {
            store.save(term(), Optional.of(request.candidate()));
            resetTimer();
        }
        return new VoteResponse(term(), id, grant);
    }

    // A candidate must hold every committed entry, so its log may not be behind the voter's.
    private boolean upToDate(long lastIndex, long lastTerm) {
        long ownLastTerm = store.termAt(store.lastIndex());
        return lastTerm > ownLastTerm || lastTerm == ownLastTerm && lastIndex >= store.lastIndex();
    }

    private AppendResponse handleAppend(AppendRequest request) {
        if (request.term() < term()) {
            return new AppendResponse(term(), id, false, store.lastIndex());
        }
        if (role == Role.LEADER && request.term() == term()) {
            throw new IllegalStateException(id + " and " + request.leader() + " both lead term " + term());
        }
        if (request.term() > term() || role != Role.FOLLOWER) {
            stepDown(request.term());
        }
        leader = request.leader();
        resetTimer();
        if (request.previousIndex() > store.lastIndex()) {
            return new AppendResponse(term(), id, false, store.lastIndex());
        }
        if (store.termAt(request.previousIndex()) != request.previousTerm()) {
            return new AppendResponse(term(), id, false, request.previousIndex() - 1);
        }
        takeEntries(request.entries());
        long lastNew = request.previousIndex() + request.entries().size();
        commitIndex = Math.max(commitIndex, Math.min(request.leaderCommit(), lastNew));
        return new AppendResponse(term(), id, true, lastNew);
    }

    // Skips entries already held, and drops a differing tail, which was never committed.
    private void takeEntries(List<Entry> entries) {
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.index() <= store.lastIndex()) {
                if (store.termAt(entry.index()) == entry.term()) {
                    continue;
                }
                if (entry.index() <= commitIndex) {
                    throw new IllegalStateException(id + " was asked to replace committed entry " + entry.index());
                }
                store.truncateFrom(entry.index());
            }
            store.append(entries.subList(i, entries.size()));
            return;
        }
    }

    private void afterAppend(AppendResponse response) {
        String peer = response.follower();
        long matched = matchIndex.getOrDefault(peer, 0L);
        if (response.success()) {
            matchIndex.put(peer, Math.max(matched, response.index()));
            nextIndex.put(peer, Math.max(nextIndex.get(peer), response.index() + 1));
            advanceCommit();
            if (nextIndex.get(peer) <= store.lastIndex()) {
                sendAppend(peer);
            }
        } else {
            long next = Math.max(matched + 1, Math.min(nextIndex.get(peer) - 1, response.index() + 1));
            if (next < nextIndex.get(peer)) {
                nextIndex.put(peer, next);
                sendAppend(peer);
            }
        }
    }

    // Only an entry of this leader's own term is committed by counting; earlier ones follow it.
    private void advanceCommit() {
        for (long index = store.lastIndex(); index > commitIndex; index--) {
            if (store.termAt(index) != term()) {
                return;
            }
            long at = index;
            long holders = 1 + peers.stream().filter(peer -> matchIndex.getOrDefault(peer, 0L) >= at).count();
            if (hasMajority(holders)) {
                commitIndex = index;
                return;
            }
        }
    }

    private void becomeLeader() {
        role = Role.LEADER;
        leader = id;
        elapsed = 0;
        nextIndex.clear();
        matchIndex.clear();
        for (String peer : peers) {
            nextIndex.put(peer, store.lastIndex() + 1);
        }
        appendOwn("");
        peers.forEach(this::sendAppend);
    }

    private long appendOwn(String command) {
        long index = store.lastIndex() + 1;
        store.append(List.of(new Entry(index, term(), command)));
        advanceCommit();
        return index;
    }

    // A newer term means this node's role is out of date; its vote is kept only within a term.
    private void stepDown(long newTerm) {
        if (newTerm > term()) {
            store.save(newTerm, Optional.empty());
        }
        role = Role.FOLLOWER;
        leader = null;
        resetTimer();
    }

    private void sendAppend(String peer) {
        long next = nextIndex.get(peer);
        List<Entry> entries = store.entries(next, MAX_ENTRIES_PER_APPEND);
        outgoing.add(new Outgoing(peer,
                new AppendRequest(term(), id, next - 1, store.termAt(next - 1), entries, commitIndex)));
    }

    private boolean hasMajority(long members) {
        return members > (peers.size() + 1) / 2;
    }

    // A random wait, so that nodes rarely time out together and split the vote.
    private void resetTimer() {
        elapsed = 0;
        timeout = config.electionTicks() + random.nextInt(config.electionTicks());
    }
}
