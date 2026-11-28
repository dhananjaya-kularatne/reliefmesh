package io.reliefmesh.crdt.clock;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Checks the merge laws and the comparison rules against many random version vectors.
 *
 * <p>Vectors use only four replicas and small counts, so random pairs often share replicas,
 * tie on counts, or are equal. Those are the cases where mistakes hide.
 */
class VersionVectorPropertiesTest {

    private static final List<ReplicaId> REPLICAS =
            List.of(ReplicaId.of("a"), ReplicaId.of("b"), ReplicaId.of("c"), ReplicaId.of("d"));

    @Test
    void mergeIsCommutative() {
        Randomized.check(random -> {
            VersionVector a = randomVector(random);
            VersionVector b = randomVector(random);

            assertThat(a.merge(b)).isEqualTo(b.merge(a));
        });
    }

    @Test
    void mergeIsAssociative() {
        Randomized.check(random -> {
            VersionVector a = randomVector(random);
            VersionVector b = randomVector(random);
            VersionVector c = randomVector(random);

            assertThat(a.merge(b).merge(c)).isEqualTo(a.merge(b.merge(c)));
        });
    }

    @Test
    void mergeIsIdempotent() {
        Randomized.check(random -> {
            VersionVector a = randomVector(random);

            assertThat(a.merge(a)).isEqualTo(a);
        });
    }

    @Test
    void mergeIncludesBothInputs() {
        Randomized.check(random -> {
            VersionVector a = randomVector(random);
            VersionVector b = randomVector(random);
            VersionVector merged = a.merge(b);

            assertThat(merged.includes(a)).isTrue();
            assertThat(merged.includes(b)).isTrue();
        });
    }

    @Test
    void compareGivesTheMirrorAnswerTheOtherWayRound() {
        Randomized.check(random -> {
            VersionVector a = randomVector(random);
            VersionVector b = randomVector(random);

            assertThat(b.compare(a)).isEqualTo(mirror(a.compare(b)));
        });
    }

    @Test
    void includesMeansMergingAddsNothing() {
        Randomized.check(random -> {
            VersionVector a = randomVector(random);
            VersionVector b = randomVector(random);

            assertThat(a.includes(b)).isEqualTo(a.merge(b).equals(a));
        });
    }

    @Test
    void incrementAlwaysMovesForward() {
        Randomized.check(random -> {
            VersionVector a = randomVector(random);
            ReplicaId replica = REPLICAS.get(random.nextInt(REPLICAS.size()));

            assertThat(a.increment(replica).compare(a)).isEqualTo(Causality.AFTER);
        });
    }

    /** A vector where each of the four replicas has a count from 0 to 4. */
    private static VersionVector randomVector(Random random) {
        TreeMap<ReplicaId, Long> counters = new TreeMap<>();
        for (ReplicaId replica : REPLICAS) {
            counters.put(replica, (long) random.nextInt(5));
        }
        return VersionVector.of(counters);
    }

    private static Causality mirror(Causality causality) {
        return switch (causality) {
            case BEFORE -> Causality.AFTER;
            case AFTER -> Causality.BEFORE;
            case EQUAL, CONCURRENT -> causality;
        };
    }
}
