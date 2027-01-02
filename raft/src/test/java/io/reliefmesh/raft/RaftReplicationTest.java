package io.reliefmesh.raft;

import static io.reliefmesh.raft.ManualCluster.tickUntil;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** How a leader copies its log to followers and decides when an entry is committed. */
class RaftReplicationTest {

    private final ManualCluster cluster = new ManualCluster("a", "b", "c");

    @Test
    void aProposalIsCommittedOnceAMajorityHoldsIt() {
        RaftNode a = cluster.elect("a");

        assertThat(a.propose("boat 1 to kaduwela")).hasValue(2);
        cluster.deliver();

        assertThat(a.commitIndex()).isEqualTo(2);
        assertThat(a.takeCommitted()).extracting(Entry::command).containsExactly("boat 1 to kaduwela");
        assertThat(cluster.log("b")).isEqualTo(cluster.log("a"));
    }

    @Test
    void followersLearnTheCommitFromTheNextRequest() {
        RaftNode a = cluster.elect("a");
        a.propose("x");
        cluster.deliver();
        assertThat(cluster.node("b").commitIndex()).as("not told yet").isEqualTo(1);

        cluster.run(ManualCluster.CONFIG.heartbeatTicks());

        assertThat(cluster.node("b").commitIndex()).isEqualTo(2);
        assertThat(cluster.node("b").takeCommitted()).extracting(Entry::command).containsExactly("x");
    }

    @Test
    void aNewLeaderBeginsWithAMarkerThatIsNeverApplied() {
        RaftNode a = cluster.elect("a");

        assertThat(cluster.log("a")).containsExactly(new Entry(1, 1, ""));
        assertThat(a.commitIndex()).isEqualTo(1);
        assertThat(a.takeCommitted()).isEmpty();
    }

    @Test
    void onlyTheLeaderTakesProposals() {
        cluster.elect("a");

        assertThat(cluster.node("b").propose("x")).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> cluster.node("a").propose(""));
    }

    @Test
    void withoutAMajorityNothingIsCommitted() {
        RaftNode a = cluster.elect("a");
        cluster.disconnect("b");
        cluster.disconnect("c");

        a.propose("x");
        cluster.run(50);

        assertThat(a.commitIndex()).isEqualTo(1);
        assertThat(a.takeCommitted()).isEmpty();
    }

    @Test
    void aFollowerFarBehindCatchesUpInSteps() {
        RaftNode a = cluster.elect("a");
        cluster.disconnect("c");
        IntStream.range(0, 250).forEach(i -> a.propose("command " + i));
        cluster.deliver();
        assertThat(cluster.log("c")).hasSize(1);

        cluster.reconnect("c");
        cluster.run(ManualCluster.CONFIG.heartbeatTicks());

        assertThat(cluster.log("c")).isEqualTo(cluster.log("a")).hasSize(251);
    }

    @Test
    void aFollowerDropsATailTheNewLeaderDoesNotHave() {
        RaftNode b = cluster.node("b");
        b.handle(new AppendRequest(1, "a", 0, 0, List.of(new Entry(1, 1, "x"), new Entry(2, 1, "y")), 0));

        AppendResponse answer = (AppendResponse) b.handle(
                new AppendRequest(2, "c", 1, 1, List.of(new Entry(2, 2, "z")), 1));

        assertThat(answer).isEqualTo(new AppendResponse(2, "b", true, 2));
        assertThat(cluster.log("b")).containsExactly(new Entry(1, 1, "x"), new Entry(2, 2, "z"));
        assertThat(b.commitIndex()).isEqualTo(1);
    }

    @Test
    void aFollowerMissingThePreviousEntrySaysWhereToResume() {
        RaftNode b = cluster.node("b");

        AppendResponse missing = (AppendResponse) b.handle(
                new AppendRequest(1, "a", 5, 1, List.of(new Entry(6, 1, "x")), 0));
        b.handle(new AppendRequest(1, "a", 0, 0, List.of(new Entry(1, 1, "x"), new Entry(2, 1, "y")), 0));
        AppendResponse differs = (AppendResponse) b.handle(
                new AppendRequest(2, "c", 2, 2, List.of(new Entry(3, 2, "z")), 0));

        assertThat(missing).isEqualTo(new AppendResponse(1, "b", false, 0));
        assertThat(differs).isEqualTo(new AppendResponse(2, "b", false, 1));
    }

    @Test
    void aLateCopyOfAnOldRequestLosesNothing() {
        RaftNode b = cluster.node("b");
        AppendRequest first = new AppendRequest(1, "a", 0, 0, List.of(new Entry(1, 1, "x")), 0);
        b.handle(first);
        b.handle(new AppendRequest(1, "a", 1, 1, List.of(new Entry(2, 1, "y")), 2));

        AppendResponse again = (AppendResponse) b.handle(first);

        assertThat(again.success()).isTrue();
        assertThat(cluster.log("b")).hasSize(2);
        assertThat(b.commitIndex()).isEqualTo(2);
    }

    @Test
    void aCommittedEntryIsNeverReplaced() {
        RaftNode b = cluster.node("b");
        b.handle(new AppendRequest(1, "a", 0, 0, List.of(new Entry(1, 1, "x")), 1));

        assertThatIllegalStateException().isThrownBy(
                () -> b.handle(new AppendRequest(2, "c", 0, 0, List.of(new Entry(1, 2, "other")), 0)));
    }

    @Test
    void aCandidateWhoseLogIsBehindGetsNoVote() {
        RaftNode c = cluster.node("c");
        c.handle(new AppendRequest(2, "a", 0, 0, List.of(new Entry(1, 1, "x"), new Entry(2, 2, "y")), 0));

        assertThat(c.handle(new VoteRequest(3, "b", 5, 1))).as("older last term")
                .isEqualTo(new VoteResponse(3, "c", false));
        assertThat(c.handle(new VoteRequest(4, "b", 1, 2))).as("shorter log")
                .isEqualTo(new VoteResponse(4, "c", false));
        assertThat(c.handle(new VoteRequest(5, "b", 2, 2))).as("just as long")
                .isEqualTo(new VoteResponse(5, "c", true));
    }

    @Test
    void entriesFromAnEarlierTermCommitOnlyThroughTheNewLeadersOwn() {
        RaftNode a = cluster.elect("a");
        cluster.disconnect("c");
        a.propose("x");
        cluster.disconnect("b");
        cluster.deliver();
        // "x" reached only a. Now a loses its lead to b, then wins it back in a later term.
        cluster.reconnect("b");
        cluster.reconnect("c");

        RaftNode again = cluster.restart("a");
        tickUntil(again, () -> again.role() == Role.CANDIDATE);
        cluster.deliver();

        assertThat(again.role()).isEqualTo(Role.LEADER);
        assertThat(cluster.log("a")).extracting(Entry::term).containsExactly(1L, 1L, again.term());
        assertThat(again.commitIndex()).isEqualTo(3);
        assertThat(cluster.log("b")).isEqualTo(cluster.log("a"));
    }

    @Test
    void anEntryFromAnEarlierTermIsNotCommittedByCountingAlone() {
        cluster.store("a").save(1, Optional.empty());
        cluster.store("a").append(List.of(new Entry(1, 1, "x")));
        RaftNode a = cluster.node("a");
        tickUntil(a, () -> a.role() == Role.CANDIDATE);
        a.takeOutgoing().forEach(out -> a.receive(cluster.node(out.to()).handle(out.request())));
        a.takeOutgoing();
        assertThat(a.role()).isEqualTo(Role.LEADER);

        // Both followers hold entry 1, from term 1, but not yet the leader's own marker.
        a.receive(new AppendResponse(a.term(), "b", true, 1));
        a.receive(new AppendResponse(a.term(), "c", true, 1));

        assertThat(a.commitIndex()).isZero();
        a.receive(new AppendResponse(a.term(), "b", true, 2));
        assertThat(a.commitIndex()).as("its marker is on a majority").isEqualTo(2);
    }

    @Test
    void aFollowerCommitsNoFurtherThanWhatItHasFromTheLeader() {
        RaftNode b = cluster.node("b");
        b.handle(new AppendRequest(1, "a", 0, 0, List.of(new Entry(1, 1, "x"), new Entry(2, 1, "y")), 0));

        // The leader is far ahead and sends one batch: entry 2 differs, and 3 onwards come later.
        b.handle(new AppendRequest(2, "c", 1, 1, List.of(new Entry(2, 2, "z")), 5));

        assertThat(b.commitIndex()).isEqualTo(2);
    }

    @Test
    void aNodeAloneCommitsAtOnce() {
        RaftNode alone = new RaftNode("a", Set.of("a"), ManualCluster.CONFIG, new InMemoryRaftStore(),
                new Random(1));
        tickUntil(alone, () -> alone.role() == Role.LEADER);

        alone.propose("x");

        assertThat(alone.takeCommitted()).extracting(Entry::command).containsExactly("x");
    }

    @Test
    void aRestartedNodeAppliesEverythingAgainOnceItLearnsTheCommit() {
        RaftNode a = cluster.elect("a");
        a.propose("x");
        a.propose("y");
        cluster.run(ManualCluster.CONFIG.heartbeatTicks());
        cluster.node("b").takeCommitted();

        RaftNode b = cluster.restart("b");
        assertThat(b.takeCommitted()).isEmpty();
        cluster.run(ManualCluster.CONFIG.heartbeatTicks());

        assertThat(b.takeCommitted()).extracting(Entry::command).containsExactly("x", "y");
    }
}
