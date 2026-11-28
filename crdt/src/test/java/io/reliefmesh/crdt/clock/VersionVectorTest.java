package io.reliefmesh.crdt.clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class VersionVectorTest {

    private static final ReplicaId A = ReplicaId.of("a");
    private static final ReplicaId B = ReplicaId.of("b");
    private static final ReplicaId C = ReplicaId.of("c");

    @Test
    void emptyHasSeenNothingFromAnyone() {
        assertThat(VersionVector.empty().get(A)).isZero();
        assertThat(VersionVector.empty().counters()).isEmpty();
    }

    @Test
    void incrementAddsOneForThatReplicaOnly() {
        VersionVector vector = VersionVector.empty().increment(A).increment(A).increment(B);

        assertThat(vector.get(A)).isEqualTo(2);
        assertThat(vector.get(B)).isEqualTo(1);
        assertThat(vector.get(C)).isZero();
    }

    @Test
    void incrementLeavesTheOriginalUnchanged() {
        VersionVector original = VersionVector.of(Map.of(A, 1L));

        original.increment(A);

        assertThat(original.get(A)).isEqualTo(1);
    }

    @Test
    void zeroCountsAreNotStored() {
        assertThat(VersionVector.of(Map.of(A, 0L))).isEqualTo(VersionVector.empty());
    }

    @Test
    void equalWhenCountsAreEqual() {
        assertThat(VersionVector.of(Map.of(A, 2L, B, 1L)))
                .isEqualTo(VersionVector.empty().increment(B).increment(A).increment(A));
    }

    @Test
    void mergeTakesTheLargerCountForEachReplica() {
        VersionVector colombo = VersionVector.of(Map.of(A, 3L, B, 0L));
        VersionVector gampaha = VersionVector.of(Map.of(A, 1L, B, 4L, C, 2L));

        assertThat(colombo.merge(gampaha)).isEqualTo(VersionVector.of(Map.of(A, 3L, B, 4L, C, 2L)));
    }

    @Test
    void equalVectors() {
        VersionVector vector = VersionVector.of(Map.of(A, 2L, B, 1L));

        assertThat(vector.compare(VersionVector.of(Map.of(A, 2L, B, 1L)))).isEqualTo(Causality.EQUAL);
    }

    @Test
    void aVectorThatHasSeenLessIsBefore() {
        VersionVector less = VersionVector.of(Map.of(A, 1L, B, 1L));
        VersionVector more = VersionVector.of(Map.of(A, 2L, B, 1L));

        assertThat(less.compare(more)).isEqualTo(Causality.BEFORE);
        assertThat(more.compare(less)).isEqualTo(Causality.AFTER);
    }

    @Test
    void aReplicaMissingFromOneVectorCountsAsZero() {
        VersionVector without = VersionVector.of(Map.of(A, 1L));
        VersionVector with = VersionVector.of(Map.of(A, 1L, C, 1L));

        assertThat(without.compare(with)).isEqualTo(Causality.BEFORE);
    }

    @Test
    void eachHavingSeenSomethingTheOtherHasNotIsConcurrent() {
        VersionVector first = VersionVector.of(Map.of(A, 2L, B, 1L));
        VersionVector second = VersionVector.of(Map.of(A, 1L, B, 2L));

        assertThat(first.compare(second)).isEqualTo(Causality.CONCURRENT);
        assertThat(second.compare(first)).isEqualTo(Causality.CONCURRENT);
    }

    @Test
    void includesMeansEqualOrAfter() {
        VersionVector less = VersionVector.of(Map.of(A, 1L));
        VersionVector more = VersionVector.of(Map.of(A, 2L));
        VersionVector concurrent = VersionVector.of(Map.of(B, 1L));

        assertThat(more.includes(less)).isTrue();
        assertThat(more.includes(more)).isTrue();
        assertThat(less.includes(more)).isFalse();
        assertThat(more.includes(concurrent)).isFalse();
    }

    @Test
    void countersCannotBeChangedFromOutside() {
        Map<ReplicaId, Long> input = new HashMap<>(Map.of(A, 1L));
        VersionVector vector = VersionVector.of(input);

        input.put(A, 5L);

        assertThat(vector.get(A)).isEqualTo(1);
        assertThatThrownBy(() -> vector.counters().put(B, 1L))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsNegativeCounts() {
        assertThatThrownBy(() -> VersionVector.of(Map.of(A, -1L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void printsAsAMap() {
        assertThat(VersionVector.of(Map.of(B, 1L, A, 2L))).hasToString("{a=2, b=1}");
    }
}
