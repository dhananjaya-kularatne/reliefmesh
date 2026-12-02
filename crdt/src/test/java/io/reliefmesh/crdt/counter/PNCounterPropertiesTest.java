package io.reliefmesh.crdt.counter;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.CrdtLaws;
import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class PNCounterPropertiesTest {

    private static final List<ReplicaId> REPLICAS =
            List.of(ReplicaId.of("a"), ReplicaId.of("b"), ReplicaId.of("c"));

    @Test
    void mergeIsCommutative() {
        CrdtLaws.assertCommutative(PNCounterPropertiesTest::randomCounter);
    }

    @Test
    void mergeIsAssociative() {
        CrdtLaws.assertAssociative(PNCounterPropertiesTest::randomCounter);
    }

    @Test
    void mergeIsIdempotent() {
        CrdtLaws.assertIdempotent(PNCounterPropertiesTest::randomCounter);
    }

    /**
     * Replicas add and subtract on their own copies and send each change as a delta. The
     * deltas reach another replica in a random order, some of them twice. The value must still
     * be exact.
     */
    @Test
    void deltasInAnyOrderAndRepeatedGiveTheExactValue() {
        Randomized.check(random -> {
            Map<ReplicaId, PNCounter> copies = new HashMap<>();
            REPLICAS.forEach(replica -> copies.put(replica, PNCounter.empty()));
            List<PNCounter> sent = new ArrayList<>();
            long expectedValue = 0;

            int changes = random.nextInt(1, 30);
            for (int i = 0; i < changes; i++) {
                ReplicaId replica = REPLICAS.get(random.nextInt(REPLICAS.size()));
                long amount = random.nextLong(1, 6);
                PNCounter delta;
                if (random.nextBoolean()) {
                    delta = copies.get(replica).incrementDelta(replica, amount);
                    expectedValue += amount;
                } else {
                    delta = copies.get(replica).decrementDelta(replica, amount);
                    expectedValue -= amount;
                }
                copies.put(replica, copies.get(replica).merge(delta));
                sent.add(delta);
            }

            List<PNCounter> delivered = new ArrayList<>(sent);
            for (PNCounter delta : sent) {
                if (random.nextInt(3) == 0) {
                    delivered.add(delta);
                }
            }
            Collections.shuffle(delivered, random);

            PNCounter receiver = PNCounter.empty();
            for (PNCounter delta : delivered) {
                receiver = receiver.merge(delta);
            }

            assertThat(receiver.value()).isEqualTo(expectedValue);
        });
    }

    private static PNCounter randomCounter(Random random) {
        return new PNCounter(randomGCounter(random), randomGCounter(random));
    }

    /** A grow-only counter where each of three replicas has a count from 0 to 4. */
    private static GCounter randomGCounter(Random random) {
        TreeMap<ReplicaId, Long> counts = new TreeMap<>();
        for (ReplicaId replica : REPLICAS) {
            counts.put(replica, (long) random.nextInt(5));
        }
        return GCounter.of(counts);
    }
}
