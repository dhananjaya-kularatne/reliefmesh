package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.harness.Network.Conditions;
import io.reliefmesh.raft.Role;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Raft elections over the simulated network: one leader per term, and always a leader again. */
class RaftElectionTest {

    @Test
    void aClusterAgreesOnOneLeaderQuickly() {
        Cluster cluster = new Cluster(new Random(1), 5);

        String leader = cluster.awaitLeader(100);

        assertThat(cluster.raft.member(leader).node().term()).isPositive();
    }

    @Test
    void aMinorityCutOffCannotElectALeader() {
        Cluster cluster = new Cluster(new Random(2), 5);
        String first = cluster.awaitLeader(100);
        String buddy = cluster.raft.members().stream().map(RaftMember::id).filter(id -> !id.equals(first))
                .findFirst().orElseThrow();
        cluster.network.split(Set.of(first, buddy));

        cluster.run(300);

        assertThat(cluster.raft.member(buddy).node().role()).isNotEqualTo(Role.LEADER);
        Set<String> majorityLeaders = cluster.raft.members().stream()
                .filter(member -> !Set.of(first, buddy).contains(member.id()))
                .filter(member -> member.node().role() == Role.LEADER).map(RaftMember::id)
                .collect(Collectors.toSet());
        assertThat(majorityLeaders).as("the larger side elects its own").hasSize(1);

        cluster.network.heal();
        String after = cluster.awaitLeader(500);
        assertThat(cluster.raft.member(first).node().term()).isGreaterThan(1);
        assertThat(cluster.checker.leaders()).containsValue(after);
    }

    @Test
    void aCrashedLeaderIsReplacedAndRejoinsAsAFollower() {
        Cluster cluster = new Cluster(new Random(3), 3);
        String first = cluster.awaitLeader(100);

        cluster.raft.member(first).crash();
        String second = cluster.awaitLeader(500);
        cluster.raft.member(first).restart();
        String third = cluster.awaitLeader(500);

        assertThat(second).isNotEqualTo(first);
        assertThat(cluster.raft.member(first).node().leader()).contains(third);
    }

    @Test
    void noQuorumMeansNoLeader() {
        Cluster cluster = new Cluster(new Random(4), 3);
        String leader = cluster.awaitLeader(100);
        RaftMember alone = cluster.raft.members().stream().filter(member -> !member.id().equals(leader))
                .findFirst().orElseThrow();
        cluster.raft.members().stream().filter(member -> member != alone).forEach(RaftMember::crash);

        cluster.run(300);

        assertThat(alone.node().role()).isNotEqualTo(Role.LEADER);
        assertThat(alone.node().leader()).isEmpty();
    }

    @Test
    void oneLeaderPerTermThroughCrashesSplitsAndLossAndThenALeaderAgain() {
        AtomicInteger crashes = new AtomicInteger();
        AtomicInteger splits = new AtomicInteger();
        AtomicInteger elections = new AtomicInteger();
        Randomized.check(100, random -> {
            Cluster cluster = new Cluster(random, random.nextInt(1, 6));
            cluster.network.conditions(new Conditions(random.nextDouble(0.3), random.nextDouble(0.3),
                    random.nextDouble(0.3), Duration.ofMillis(random.nextInt(0, 2_000))));
            cluster.faults(random.nextDouble(0.01), random.nextDouble(0.05), random.nextDouble(0.01),
                    random.nextDouble(0.05));
            cluster.run(random.nextInt(1, 3_000));
            cluster.repair();

            cluster.awaitLeader(1_000);
            List<String> trace = cluster.network.trace();
            crashes.addAndGet((int) trace.stream().filter(line -> line.endsWith(" down")).count());
            splits.addAndGet((int) trace.stream().filter(line -> line.contains("split off")).count());
            elections.addAndGet(cluster.checker.leaders().size());
        });
        assertThat(crashes).as("crashes").hasPositiveValue();
        assertThat(splits).as("splits").hasPositiveValue();
        assertThat(elections.get()).as("leaders elected").isGreaterThan(200);
    }
}
