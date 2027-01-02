package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.harness.Network.Conditions;
import io.reliefmesh.raft.Entry;
import io.reliefmesh.raft.Role;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Raft logs over the simulated network: committed commands reach everyone, once, in one order. */
class RaftLogTest {

    @Test
    void committedCommandsReachEveryMemberInOneOrder() {
        Cluster cluster = new Cluster(new Random(1), 5);
        String leader = cluster.awaitLeader(100);
        List<String> commands = IntStream.range(0, 50).mapToObj(i -> "boat " + i).toList();

        commands.forEach(command -> cluster.propose(leader, command));
        cluster.awaitApplied("boat 49", 100);

        assertThat(cluster.raft.members()).allSatisfy(member -> assertThat(member.applied()).isEqualTo(commands));
    }

    @Test
    void aLeaderCutOffCannotCommitAndItsEntryIsReplaced() {
        Cluster cluster = new Cluster(new Random(2), 5);
        String old = cluster.awaitLeader(100);
        cluster.network.split(Set.of(old));
        cluster.propose(old, "lost");

        cluster.run(300);
        assertThat(cluster.raft.member(old).node().role()).as("it still thinks it leads").isEqualTo(Role.LEADER);
        assertThat(cluster.checker.committedCommands()).doesNotContain("lost");
        String majority = cluster.raft.members().stream().map(RaftMember::id).filter(id -> !id.equals(old))
                .filter(id -> cluster.raft.member(id).node().role() == Role.LEADER).findFirst().orElseThrow();
        cluster.propose(majority, "kept");
        cluster.network.heal();
        cluster.awaitApplied("kept", 500);

        assertThat(cluster.raft.member(old).log()).extracting(Entry::command).doesNotContain("lost");
        assertThat(cluster.raft.member(old).log()).isEqualTo(cluster.raft.member(majority).log());
    }

    @Test
    void aMemberThatWasDownLongCatchesUpAndAppliesEverything() {
        Cluster cluster = new Cluster(new Random(3), 3);
        String leader = cluster.awaitLeader(100);
        RaftMember late = cluster.raft.members().stream().filter(member -> !member.id().equals(leader))
                .findFirst().orElseThrow();
        late.crash();
        IntStream.range(0, 300).forEach(i -> cluster.propose(leader, "supply " + i));
        cluster.run(50);

        late.restart();
        cluster.awaitApplied("supply 299", 500);

        assertThat(late.applied()).hasSize(300).isEqualTo(cluster.checker.committedCommands());
    }

    @Test
    void everyCommittedCommandIsAppliedOnceInOneOrderThroughAnyFaults() {
        AtomicInteger committed = new AtomicInteger();
        AtomicInteger crashes = new AtomicInteger();
        Randomized.check(100, random -> {
            Cluster cluster = new Cluster(random, random.nextInt(1, 6));
            cluster.network.conditions(new Conditions(random.nextDouble(0.3), random.nextDouble(0.3),
                    random.nextDouble(0.3), Duration.ofMillis(random.nextInt(0, 2_000))));
            cluster.faults(random.nextDouble(0.01), random.nextDouble(0.05), random.nextDouble(0.01),
                    random.nextDouble(0.05));
            cluster.proposals(random.nextDouble(0.2));
            cluster.run(random.nextInt(1, 3_000));
            cluster.repair();

            String leader = cluster.awaitLeader(1_000);
            cluster.propose(leader, "final");
            cluster.awaitApplied("final", 1_000);

            List<String> commands = cluster.checker.committedCommands();
            assertThat(commands).doesNotHaveDuplicates();
            assertThat(cluster.proposed()).containsAll(commands);
            assertThat(cluster.raft.members()).allSatisfy(member -> assertThat(member.applied()).isEqualTo(commands));
            committed.addAndGet(commands.size());
            crashes.addAndGet((int) cluster.network.trace().stream().filter(line -> line.endsWith(" down")).count());
        });
        assertThat(committed.get()).as("commands committed").isGreaterThan(1_000);
        assertThat(crashes).as("crashes").hasPositiveValue();
    }
}
