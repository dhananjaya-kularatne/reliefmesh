package io.reliefmesh.crdt;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.clock.HybridLogicalClock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Simulates replicas exchanging changes over a network that reorders, loses and duplicates
 * messages, then checks they converge with no change lost.
 */
public final class Convergence {

    private static final int REPLICA_COUNT = 4;
    private static final int MAX_STEPS = 200;

    /** Makes one local change on a replica and returns it as a delta. */
    @FunctionalInterface
    public interface Change<T> {
        T delta(ReplicaId replica, T current, HybridLogicalClock clock, Random random);
    }

    private record Message<T>(int from, int to, T payload) {}

    private Convergence() {}

    /** Runs the simulation many times with random seeds, starting every replica at {@code initial}. */
    public static <T extends Crdt<T>> void assertConverges(T initial, Change<T> change) {
        Randomized.check(random -> runOnce(initial, change, random));
    }

    private static <T extends Crdt<T>> void runOnce(T initial, Change<T> change, Random random) {
        AtomicLong time = new AtomicLong(1_000_000);
        List<ReplicaId> replicas = new ArrayList<>();
        List<HybridLogicalClock> clocks = new ArrayList<>();
        List<T> copies = new ArrayList<>();
        for (int i = 0; i < REPLICA_COUNT; i++) {
            ReplicaId replica = ReplicaId.of("replica-" + i);
            long skew = random.nextLong(-30_000, 30_001);
            replicas.add(replica);
            clocks.add(new HybridLogicalClock(replica, () -> time.get() + skew, Duration.ofSeconds(60)));
            copies.add(initial);
        }

        List<Message<T>> inFlight = new ArrayList<>();
        Set<Integer> brokenLinks = new HashSet<>();
        T everyChange = initial;

        int steps = random.nextInt(1, MAX_STEPS + 1);
        for (int step = 0; step < steps; step++) {
            time.addAndGet(random.nextLong(0, 1_000));
            int action = random.nextInt(10);

            if (action < 5) {
                int at = random.nextInt(REPLICA_COUNT);
                T delta = change.delta(replicas.get(at), copies.get(at), clocks.get(at), random);
                copies.set(at, copies.get(at).merge(delta));
                everyChange = everyChange.merge(delta);
                for (int to = 0; to < REPLICA_COUNT; to++) {
                    if (to != at) {
                        inFlight.add(new Message<>(at, to, delta));
                    }
                }
            } else if (action < 8) {
                if (!inFlight.isEmpty()) {
                    int index = random.nextInt(inFlight.size());
                    Message<T> message = random.nextInt(10) == 0
                            ? inFlight.get(index)
                            : inFlight.remove(index);
                    boolean lost = brokenLinks.contains(link(message.from(), message.to()))
                            || random.nextInt(10) == 0;
                    if (!lost) {
                        copies.set(message.to(), copies.get(message.to()).merge(message.payload()));
                    }
                }
            } else if (action < 9) {
                int from = random.nextInt(REPLICA_COUNT);
                int to = random.nextInt(REPLICA_COUNT);
                if (from != to && !brokenLinks.contains(link(from, to))) {
                    copies.set(to, copies.get(to).merge(copies.get(from)));
                }
            } else {
                int a = random.nextInt(REPLICA_COUNT);
                int b = random.nextInt(REPLICA_COUNT);
                if (a != b && !brokenLinks.remove(link(a, b))) {
                    brokenLinks.add(link(a, b));
                }
            }
        }

        for (int from = 0; from < REPLICA_COUNT; from++) {
            for (int to = 0; to < REPLICA_COUNT; to++) {
                copies.set(to, copies.get(to).merge(copies.get(from)));
            }
        }

        for (int i = 0; i < REPLICA_COUNT; i++) {
            assertThat(copies.get(i)).as("replica %d after healing", i).isEqualTo(everyChange);
        }
    }

    /** Identifies the link between two replicas, the same whichever way round. */
    private static int link(int a, int b) {
        return Math.min(a, b) * REPLICA_COUNT + Math.max(a, b);
    }
}
