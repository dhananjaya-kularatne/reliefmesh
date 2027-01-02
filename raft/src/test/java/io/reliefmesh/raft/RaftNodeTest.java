package io.reliefmesh.raft;

import static io.reliefmesh.raft.ManualCluster.CONFIG;
import static io.reliefmesh.raft.ManualCluster.heartbeat;
import static io.reliefmesh.raft.ManualCluster.tickUntil;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** How one node votes, campaigns and leads, with messages passed by hand. */
class RaftNodeTest {

    private final ManualCluster cluster = new ManualCluster("a", "b", "c");

    @Test
    void aLoneNodeElectsItself() {
        RaftNode alone = new RaftNode("a", Set.of("a"), CONFIG, new InMemoryRaftStore(), new Random(1));

        tickUntil(alone, () -> alone.role() == Role.LEADER);

        assertThat(alone.term()).isEqualTo(1);
        assertThat(alone.leader()).contains("a");
    }

    @Test
    void aFollowerAsksEveryoneForAVoteOnceItsTimeoutPasses() {
        RaftNode a = cluster.node("a");
        int ticks = tickUntil(a, () -> a.role() == Role.CANDIDATE);

        assertThat(ticks).isBetween(CONFIG.electionTicks(), 2 * CONFIG.electionTicks() - 1);
        assertThat(a.term()).isEqualTo(1);
        assertThat(a.takeOutgoing()).containsExactly(new Outgoing("b", new VoteRequest(1, "a", 0, 0)),
                new Outgoing("c", new VoteRequest(1, "a", 0, 0)));
    }

    @Test
    void eachWaitIsDrawnAgainSoThatTiedCandidatesDrawApart() {
        RaftNode a = cluster.node("a");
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
        RaftNode a = cluster.elect("a");

        assertThat(a.role()).isEqualTo(Role.LEADER);
        assertThat(cluster.node("b").leader()).contains("a");
        assertThat(cluster.node("c").leader()).contains("a");
        assertThat(cluster.node("b").term()).isEqualTo(1);
    }

    @Test
    void heartbeatsKeepFollowersFromStartingElections() {
        RaftNode a = cluster.elect("a");

        cluster.run(20 * CONFIG.electionTicks());

        assertThat(a.role()).isEqualTo(Role.LEADER);
        for (String id : List.of("a", "b", "c")) {
            assertThat(cluster.node(id).term()).isEqualTo(1);
        }
    }

    @Test
    void aNodeVotesOnlyOncePerTerm() {
        RaftNode c = cluster.node("c");

        assertThat(c.handle(new VoteRequest(1, "a", 0, 0))).isEqualTo(new VoteResponse(1, "c", true));
        assertThat(c.handle(new VoteRequest(1, "b", 0, 0))).isEqualTo(new VoteResponse(1, "c", false));
        assertThat(c.handle(new VoteRequest(1, "a", 0, 0))).as("asked again")
                .isEqualTo(new VoteResponse(1, "c", true));
        assertThat(c.handle(new VoteRequest(2, "b", 0, 0))).as("a new term")
                .isEqualTo(new VoteResponse(2, "c", true));
    }

    @Test
    void aRestartedNodeRemembersItsVote() {
        cluster.node("c").handle(new VoteRequest(1, "a", 0, 0));

        RaftNode restarted = cluster.restart("c");

        assertThat(restarted.handle(new VoteRequest(1, "b", 0, 0))).isEqualTo(new VoteResponse(1, "c", false));
    }

    @Test
    void oldTermsAreTurnedDown() {
        RaftNode c = cluster.node("c");
        c.handle(new VoteRequest(5, "a", 0, 0));

        assertThat(c.handle(new VoteRequest(4, "b", 0, 0))).isEqualTo(new VoteResponse(5, "c", false));
        assertThat(c.handle(heartbeat(4, "b"))).isEqualTo(new AppendResponse(5, "c", false, 0));
        assertThat(c.leader()).isEmpty();
    }

    @Test
    void aLeaderThatSeesANewerTermStepsDown() {
        RaftNode a = cluster.elect("a");

        a.receive(new AppendResponse(7, "b", false, 0));

        assertThat(a.role()).isEqualTo(Role.FOLLOWER);
        assertThat(a.term()).isEqualTo(7);
        assertThat(cluster.store("a").votedFor()).isEmpty();
    }

    @Test
    void aCandidateHearingFromTheLeaderOfItsTermFollowsIt() {
        RaftNode b = cluster.node("b");
        tickUntil(b, () -> b.role() == Role.CANDIDATE);

        assertThat(b.handle(heartbeat(1, "a"))).isEqualTo(new AppendResponse(1, "b", true, 0));
        assertThat(b.role()).isEqualTo(Role.FOLLOWER);
        assertThat(b.leader()).contains("a");
    }

    @Test
    void votesFromAnOldTermDoNotCount() {
        RaftNode a = cluster.node("a");
        tickUntil(a, () -> a.role() == Role.CANDIDATE);
        a.takeOutgoing();
        tickUntil(a, () -> a.term() == 2);

        a.receive(new VoteResponse(1, "b", true));
        a.receive(new VoteResponse(1, "c", true));

        assertThat(a.role()).isEqualTo(Role.CANDIDATE);
    }

    @Test
    void membersMustIncludeTheNode() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new RaftNode("d", Set.of("a", "b", "c"), CONFIG, new InMemoryRaftStore(), new Random(1)));
        assertThatIllegalArgumentException().isThrownBy(() -> new RaftConfig(3, 3));
    }
}
