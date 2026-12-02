package io.reliefmesh.crdt.counter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PNCounterTest {

    private static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    private static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");

    @Test
    void startsAtZero() {
        assertThat(PNCounter.empty().value()).isZero();
    }

    @Test
    void valueIsIncreasesMinusDecreases() {
        PNCounter shelter = PNCounter.empty().increment(KAMAL, 10).decrement(KAMAL, 4);

        assertThat(shelter.value()).isEqualTo(6);
    }

    @Test
    void changesFromDifferentReplicasAddUp() {
        PNCounter shelter = PNCounter.empty()
                .increment(KAMAL, 10)
                .increment(NIMALI, 5)
                .decrement(NIMALI, 3);

        assertThat(shelter.value()).isEqualTo(12);
    }

    @Test
    void anIncrementDeltaHoldsOnlyTheNewIncreaseCount() {
        PNCounter shelter = PNCounter.empty().increment(KAMAL, 10).decrement(KAMAL, 4);

        assertThat(shelter.incrementDelta(KAMAL, 2))
                .isEqualTo(new PNCounter(GCounter.of(Map.of(KAMAL, 12L)), GCounter.empty()));
    }

    @Test
    void aDecrementDeltaHoldsOnlyTheNewDecreaseCount() {
        PNCounter shelter = PNCounter.empty().increment(KAMAL, 10).decrement(KAMAL, 4);

        assertThat(shelter.decrementDelta(KAMAL, 1))
                .isEqualTo(new PNCounter(GCounter.empty(), GCounter.of(Map.of(KAMAL, 5L))));
    }

    @Test
    void mergingDeltasIsTheSameAsChangingDirectly() {
        PNCounter shelter = PNCounter.empty().increment(KAMAL, 10);

        PNCounter viaDeltas = shelter
                .merge(shelter.decrementDelta(KAMAL, 4))
                .merge(shelter.incrementDelta(NIMALI, 2));

        assertThat(viaDeltas).isEqualTo(shelter.decrement(KAMAL, 4).increment(NIMALI, 2));
    }

    @Test
    void aDeltaReceivedTwiceIsCountedOnce() {
        PNCounter delta = PNCounter.empty().decrementDelta(KAMAL, 3);

        PNCounter hub = PNCounter.empty().increment(NIMALI, 10).merge(delta).merge(delta);

        assertThat(hub.value()).isEqualTo(7);
    }

    @Test
    void mergeCombinesWhatEachHubHasSeen() {
        PNCounter colombo = PNCounter.empty().increment(KAMAL, 10).decrement(KAMAL, 2);
        PNCounter gampaha = PNCounter.empty().increment(NIMALI, 6).decrement(NIMALI, 1);

        assertThat(colombo.merge(gampaha).value()).isEqualTo(13);
    }

    @Test
    void canGoBelowZero() {
        assertThat(PNCounter.empty().decrement(KAMAL, 3).value()).isEqualTo(-3);
    }

    @Test
    void rejectsAZeroOrNegativeAmount() {
        assertThatThrownBy(() -> PNCounter.empty().incrementDelta(KAMAL, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PNCounter.empty().decrementDelta(KAMAL, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMissingParts() {
        assertThatThrownBy(() -> new PNCounter(null, GCounter.empty()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PNCounter(GCounter.empty(), null))
                .isInstanceOf(NullPointerException.class);
    }
}
