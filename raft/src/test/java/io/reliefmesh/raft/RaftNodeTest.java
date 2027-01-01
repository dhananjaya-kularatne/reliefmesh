package io.reliefmesh.raft;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

/** How one node votes, campaigns and leads, with messages passed by hand. */
class RaftNodeTest {

    private static final RaftConfig CONFIG = new RaftConfig(10, 3);
    private static final Set<String> MEMBERS = Set.of("a", "b", "c");

    private final Map<String, RaftStore> stores = new LinkedHashMap<>();
    private final Map<String, RaftNode> nodes = new LinkedHashMap<>();

    RaftNodeTest() {
        for (String id : List.of("a", "b", "c")) {
            stores.put(id, new InMemoryRaftStore());
            nodes.put(id, node(id));
        }
    }

    @Test
    void aLoneNodeElectsItself() {
        RaftNode alone = new RaftNode("a", Set.of("a"), CONFIG, new InMemoryRaftStore(), new Random(1));

        tickUntil(alone, () -> alone.role() == Role.LEADER);

        assertThat(alone.term()).isEqualTo(1);
        assertThat(alone.leader()).contains("a");
    }

    @Test
    void aFollowerAsksEveryoneForAVoteOnceItsTimeoutPasses() {
        RaftNode a = nodes.get("a");
        int ticks = tickUntil(a, () -> a.role() == Role.CANDIDATE);

        assertThat(ticks).isBetween(CONFIG.electionTicks(), 2 * CONFIG.electionTicks() - 1);
        assertThat(a.term()).isEqualTo(1);
        assertThat(a.takeOutgoing()).containsExactly(
                new Outgoing("b", new VoteRequest(1, "a")), new Outgoing("c", new VoteRequest(1, "a")));
    }

    @Test
    void eachWaitIsDrawnAgainSoThatTiedCandidatesDrawApart() {
        RaftNode a = nodes.get("a");
        Set<Integer> waits = new HashSet<>();
        for (long term = 1; term <= 20; term++) {
            long next = term;
            int wait = tickUntil(a, () -> a.term() == next);
            assertThat(wait).isBetween(CONFIG.electionTicks(), 2 * CONFIG.electionTicks() - 1);
            waits.add(wait);
        }

        assertThat(waits).hasSizeGreaterThan(3);
    }

    @Test
    void aCandidateWithAMajorityLeadsAndEveryoneLearnsIt() {
        RaftNode a = nodes.get("a");
        tickUntil(a, () -> a.role() == Role.CANDIDATE);
        deliver();

        assertThat(a.role()).isEqualTo(Role.LEADER);
        assertThat(nodes.get("b").leader()).contains("a");
        assertThat(nodes.get("c").leader()).contains("a");
        assertThat(nodes.get("b").term()).isEqualTo(1);
    }

    @Test
    void heartbeatsKeepFollowersFromStartingElections() {
        RaftNode a = nodes.get("a");
        tickUntil(a, () -> a.role() == Role.CANDIDATE);
        deliver();

        for (int tick = 0; tick < 20 * CONFIG.electionTicks(); tick++) {
            nodes.values().forEach(RaftNode::tick);
            deliver();
        }

        assertThat(a.role()).isEqualTo(Role.LEADER);
        assertThat(nodes.values()).allSatisfy(node -> assertThat(node.term()).isEqualTo(1));
    }

    @Test
    void aNodeVotesOnlyOncePerTerm() {
        RaftNode c = nodes.get("c");

        assertThat(c.handle(new VoteRequest(1, "a"))).isEqualTo(new VoteResponse(1, "c", true));
        assertThat(c.handle(new VoteRequest(1, "b"))).isEqualTo(new VoteResponse(1, "c", false));
        assertThat(c.handle(new VoteRequest(1, "a"))).as("asked again").isEqualTo(new VoteResponse(1, "c", true));
        assertThat(c.handle(new VoteRequest(2, "b"))).as("a new term").isEqualTo(new VoteResponse(2, "c", true));
    }

    @Test
    void aRestartedNodeRemembersItsVote() {
        nodes.get("c").handle(new VoteRequest(1, "a"));

        RaftNode restarted = node("c");

        assertThat(restarted.handle(new VoteRequest(1, "b"))).isEqualTo(new VoteResponse(1, "c", false));
    }

    @Test
    void oldTermsAreTurnedDown() {
        RaftNode c = nodes.get("c");
        c.handle(new VoteRequest(5, "a"));

        assertThat(c.handle(new VoteRequest(4, "b"))).isEqualTo(new VoteResponse(5, "c", false));
        assertThat(c.handle(new AppendRequest(4, "b"))).isEqualTo(new AppendResponse(5, "c", false));
        assertThat(c.leader()).isEmpty();
    }

    @Test
    void aLeaderThatSeesANewerTermStepsDown() {
        RaftNode a = nodes.get("a");
        tickUntil(a, () -> a.role() == Role.CANDIDATE);
        deliver();

        a.receive(new AppendResponse(7, "b", false));

        assertThat(a.role()).isEqualTo(Role.FOLLOWER);
        assertThat(a.term()).isEqualTo(7);
        assertThat(stores.get("a").votedFor()).isEmpty();
    }

    @Test
    void aCandidateHearingFromTheLeaderOfItsTermFollowsIt() {
        RaftNode b = nodes.get("b");
        tickUntil(b, () -> b.role() == Role.CANDIDATE);

        assertThat(b.handle(new AppendRequest(1, "a"))).isEqualTo(new AppendResponse(1, "b", true));
        assertThat(b.role()).isEqualTo(Role.FOLLOWER);
        assertThat(b.leader()).contains("a");
    }

    @Test
    void votesFromAnOldTermDoNotCount() {
        RaftNode a = nodes.get("a");
        tickUntil(a, () -> a.role() == Role.CANDIDATE);
        a.takeOutgoing();
        tickUntil(a, () -> a.term() == 2);

        a.receive(new VoteResponse(1, "b", true));
        a.receive(new VoteResponse(1, "c", true));

        assertThat(a.role()).isEqualTo(Role.CANDIDATE);
    }

    @Test
    void membersMustIncludeTheNode() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new RaftNode("d", MEMBERS, CONFIG, new InMemoryRaftStore(), new Random(1)));
        assertThatIllegalArgumentException().isThrownBy(() -> new RaftConfig(3, 3));
    }

    private RaftNode node(String id) {
        return new RaftNode(id, MEMBERS, CONFIG, stores.get(id), new Random(id.hashCode()));
    }

    private static int tickUntil(RaftNode node, BooleanSupplier done) {
        for (int tick = 1; tick <= 1_000; tick++) {
            node.tick();
            if (done.getAsBoolean()) {
                return tick;
            }
        }
        throw new AssertionError("never happened");
    }

    // Passes every request and answer until none are left, in the order they were sent.
    private void deliver() {
        Deque<Map.Entry<String, Outgoing>> queue = new ArrayDeque<>();
        nodes.forEach((id, node) -> node.takeOutgoing().forEach(out -> queue.add(Map.entry(id, out))));
        while (!queue.isEmpty()) {
            Map.Entry<String, Outgoing> next = queue.poll();
            RaftNode from = nodes.get(next.getKey());
            from.receive(nodes.get(next.getValue().to()).handle(next.getValue().request()));
            from.takeOutgoing().forEach(out -> queue.add(Map.entry(from.id(), out)));
        }
    }
}
