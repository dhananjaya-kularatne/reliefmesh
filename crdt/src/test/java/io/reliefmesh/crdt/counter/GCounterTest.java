package io.reliefmesh.crdt.counter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GCounterTest {

    private static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    private static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");

    @Test
    void startsAtZero() {
        assertThat(GCounter.empty().value()).isZero();
    }

    @Test
    void valueIsTheSumOfEveryReplicasCount() {
        GCounter counter = GCounter.empty().increment(KAMAL, 5).increment(NIMALI, 3);

        assertThat(counter.value()).isEqualTo(8);
        assertThat(counter.get(KAMAL)).isEqualTo(5);
        assertThat(counter.get(NIMALI)).isEqualTo(3);
    }

    @Test
    void incrementingAgainAddsToThatReplicasCount() {
        GCounter counter = GCounter.empty().increment(KAMAL, 5).increment(KAMAL, 2);

        assertThat(counter.get(KAMAL)).isEqualTo(7);
    }

    @Test
    void incrementLeavesTheOriginalUnchanged() {
        GCounter original = GCounter.empty().increment(KAMAL, 5);

        original.increment(KAMAL, 2);

        assertThat(original.value()).isEqualTo(5);
    }

    @Test
    void aDeltaHoldsOnlyTheNewCountOfThatReplica() {
        GCounter counter = GCounter.of(Map.of(KAMAL, 5L, NIMALI, 3L));

        assertThat(counter.incrementDelta(KAMAL, 2)).isEqualTo(GCounter.of(Map.of(KAMAL, 7L)));
    }

    @Test
    void mergingADeltaIsTheSameAsIncrementing() {
        GCounter counter = GCounter.of(Map.of(KAMAL, 5L, NIMALI, 3L));

        assertThat(counter.merge(counter.incrementDelta(KAMAL, 2))).isEqualTo(counter.increment(KAMAL, 2));
    }

    @Test
    void mergeKeepsTheLargerCountForEachReplica() {
        GCounter colombo = GCounter.of(Map.of(KAMAL, 5L, NIMALI, 1L));
        GCounter gampaha = GCounter.of(Map.of(KAMAL, 2L, NIMALI, 4L));

        GCounter merged = colombo.merge(gampaha);

        assertThat(merged).isEqualTo(GCounter.of(Map.of(KAMAL, 5L, NIMALI, 4L)));
        assertThat(merged.value()).isEqualTo(9);
    }

    @Test
    void aDeltaReceivedTwiceIsCountedOnce() {
        GCounter hub = GCounter.empty();
        GCounter delta = GCounter.empty().incrementDelta(KAMAL, 5);

        GCounter afterOnce = hub.merge(delta);
        GCounter afterTwice = afterOnce.merge(delta);

        assertThat(afterTwice.value()).isEqualTo(5);
        assertThat(afterTwice).isEqualTo(afterOnce);
    }

    @Test
    void anOlderDeltaArrivingLateChangesNothing() {
        GCounter phone = GCounter.empty();
        GCounter first = phone.incrementDelta(KAMAL, 5);
        phone = phone.merge(first);
        GCounter second = phone.incrementDelta(KAMAL, 2);

        GCounter hub = GCounter.empty().merge(second).merge(first);

        assertThat(hub.value()).isEqualTo(7);
    }

    @Test
    void rejectsAZeroOrNegativeAmount() {
        assertThatThrownBy(() -> GCounter.empty().incrementDelta(KAMAL, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GCounter.empty().incrementDelta(KAMAL, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNegativeCounts() {
        assertThatThrownBy(() -> GCounter.of(Map.of(KAMAL, -1L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void zeroCountsAreNotStored() {
        assertThat(GCounter.of(Map.of(KAMAL, 0L))).isEqualTo(GCounter.empty());
    }
}
