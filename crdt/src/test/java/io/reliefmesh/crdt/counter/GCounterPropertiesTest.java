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

class GCounterPropertiesTest {

    private static final List<ReplicaId> REPLICAS =
            List.of(ReplicaId.of("a"), ReplicaId.of("b"), ReplicaId.of("c"));

    @Test
    void mergeIsCommutative() {
        CrdtLaws.assertCommutative(GCounterPropertiesTest::randomCounter);
    }

    @Test
    void mergeIsAssociative() {
        CrdtLaws.assertAssociative(GCounterPropertiesTest::randomCounter);
    }

    @Test
    void mergeIsIdempotent() {
        CrdtLaws.assertIdempotent(GCounterPropertiesTest::randomCounter);
    }

    @Test
    void mergingNeverLowersTheValue() {
        Randomized.check(random -> {
            GCounter a = randomCounter(random);
            GCounter b = randomCounter(random);

            assertThat(a.merge(b).value()).isGreaterThanOrEqualTo(Math.max(a.value(), b.value()));
        });
    }

    /**
     * Replicas increment their own counts and send each change as a delta. The deltas reach
     * another replica in a random order, some of them twice. The total must still be exact.
     */
    @Test
    void deltasInAnyOrderAndRepeatedGiveTheExactTotal() {
        Randomized.check(random -> {
            Map<ReplicaId, GCounter> copies = new HashMap<>();
            REPLICAS.forEach(replica -> copies.put(replica, GCounter.empty()));
            List<GCounter> sent = new ArrayList<>();
            long expectedTotal = 0;

            int increments = random.nextInt(1, 30);
            for (int i = 0; i < increments; i++) {
                ReplicaId replica = REPLICAS.get(random.nextInt(REPLICAS.size()));
                long amount = random.nextLong(1, 6);
                GCounter delta = copies.get(replica).incrementDelta(replica, amount);
                copies.put(replica, copies.get(replica).merge(delta));
                sent.add(delta);
                expectedTotal += amount;
            }

            List<GCounter> delivered = new ArrayList<>(sent);
            for (GCounter delta : sent) {
                if (random.nextInt(3) == 0) {
                    delivered.add(delta);
                }
            }
            Collections.shuffle(delivered, random);

            GCounter receiver = GCounter.empty();
            for (GCounter delta : delivered) {
                receiver = receiver.merge(delta);
            }

            assertThat(receiver.value()).isEqualTo(expectedTotal);
        });
    }

    /** A counter where each of three replicas has a count from 0 to 4. */
    private static GCounter randomCounter(Random random) {
        TreeMap<ReplicaId, Long> counts = new TreeMap<>();
        for (ReplicaId replica : REPLICAS) {
            counts.put(replica, (long) random.nextInt(5));
        }
        return GCounter.of(counts);
    }
}
