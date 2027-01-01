package io.reliefmesh.raft;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * One member of a Raft cluster. It has no threads or network of its own: call {@link #tick()} at
 * a steady rate, pass in requests and answers, and send what {@link #takeOutgoing()} returns.
 * Not thread-safe.
 */
public final class RaftNode {

    private final String id;
    private final List<String> peers;
    private final RaftConfig config;
    private final RaftStore store;
    private final Random random;
    private final List<Outgoing> outgoing = new ArrayList<>();
    private final Set<String> votes = new HashSet<>();
    private Role role = Role.FOLLOWER;
    private String leader;
    private int elapsed;
    private int timeout;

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
                sendHeartbeats();
            }
        } else if (elapsed >= timeout) {
            startElection();
        }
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
        if (response instanceof VoteResponse vote && role == Role.CANDIDATE && vote.term() == term()
                && vote.granted()) {
            votes.add(vote.voter());
            if (hasMajority(votes)) {
                becomeLeader();
            }
        }
    }

    /** Returns the requests to send since the last call, and forgets them. */
    public List<Outgoing> takeOutgoing() {
        List<Outgoing> taken = List.copyOf(outgoing);
        outgoing.clear();
        return taken;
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

    private void startElection() {
        store.save(term() + 1, Optional.of(id));
        role = Role.CANDIDATE;
        leader = null;
        votes.clear();
        votes.add(id);
        resetTimer();
        if (hasMajority(votes)) {
            becomeLeader();
            return;
        }
        for (String peer : peers) {
            outgoing.add(new Outgoing(peer, new VoteRequest(term(), id)));
        }
    }

    private VoteResponse handleVote(VoteRequest request) {
        if (request.term() > term()) {
            stepDown(request.term());
        }
        boolean grant = request.term() == term()
                && store.votedFor().map(request.candidate()::equals).orElse(true);
        if (grant) {
            store.save(term(), Optional.of(request.candidate()));
            resetTimer();
        }
        return new VoteResponse(term(), id, grant);
    }

    private AppendResponse handleAppend(AppendRequest request) {
        if (request.term() < term()) {
            return new AppendResponse(term(), id, false);
        }
        if (role == Role.LEADER && request.term() == term()) {
            throw new IllegalStateException(id + " and " + request.leader() + " both lead term " + term());
        }
        if (request.term() > term() || role != Role.FOLLOWER) {
            stepDown(request.term());
        }
        leader = request.leader();
        resetTimer();
        return new AppendResponse(term(), id, true);
    }

    private void becomeLeader() {
        role = Role.LEADER;
        leader = id;
        elapsed = 0;
        sendHeartbeats();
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

    private void sendHeartbeats() {
        for (String peer : peers) {
            outgoing.add(new Outgoing(peer, new AppendRequest(term(), id)));
        }
    }

    private boolean hasMajority(Set<String> members) {
        return members.size() > (peers.size() + 1) / 2;
    }

    // A random wait, so that nodes rarely time out together and split the vote.
    private void resetTimer() {
        elapsed = 0;
        timeout = config.electionTicks() + random.nextInt(config.electionTicks());
    }
}
