package io.reliefmesh.crdt.register;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.clock.HybridLogicalClock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class LwwRegisterTest {

    private static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    private static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");

    @Test
    void holdsItsValueAndTimestamp() {
        HlcTimestamp at = new HlcTimestamp(1_000, 0, KAMAL);

        LwwRegister<String> status = LwwRegister.of("FULL", at);

        assertThat(status.value()).isEqualTo("FULL");
        assertThat(status.timestamp()).isEqualTo(at);
    }

    @Test
    void theLaterWriteWinsWhicheverSideItIsOn() {
        LwwRegister<String> earlier = LwwRegister.of("FULL", new HlcTimestamp(1_000, 0, KAMAL));
        LwwRegister<String> later = LwwRegister.of("HAS SPACE", new HlcTimestamp(1_005, 0, NIMALI));

        assertThat(earlier.merge(later)).isEqualTo(later);
        assertThat(later.merge(earlier)).isEqualTo(later);
    }

    @Test
    void writingWithAnOlderTimestampChangesNothing() {
        LwwRegister<String> status = LwwRegister.of("HAS SPACE", new HlcTimestamp(1_005, 0, NIMALI));

        LwwRegister<String> after = status.set("FULL", new HlcTimestamp(1_000, 0, KAMAL));

        assertThat(after.value()).isEqualTo("HAS SPACE");
    }

    @Test
    void sameWallTimeIsDecidedByTheCounterThenTheReplica() {
        LwwRegister<String> counterOne = LwwRegister.of("FULL", new HlcTimestamp(1_000, 1, NIMALI));
        LwwRegister<String> counterTwo = LwwRegister.of("HAS SPACE", new HlcTimestamp(1_000, 2, KAMAL));
        LwwRegister<String> fromKamal = LwwRegister.of("FULL", new HlcTimestamp(1_000, 1, KAMAL));

        assertThat(counterOne.merge(counterTwo).value()).isEqualTo("HAS SPACE");
        assertThat(fromKamal.merge(counterOne)).isEqualTo(counterOne);
        assertThat(counterOne.merge(fromKamal)).isEqualTo(counterOne);
    }

    @Test
    void aChangeMadeAfterSeeingAnotherWinsEvenWhenTheFirstClockWasFast() {
        HybridLogicalClock kamalsPhone =
                new HybridLogicalClock(KAMAL, () -> 1_030_000L, Duration.ofSeconds(60));
        HybridLogicalClock hub =
                new HybridLogicalClock(NIMALI, () -> 1_000_000L, Duration.ofSeconds(60));

        LwwRegister<String> full = LwwRegister.of("FULL", kamalsPhone.now());
        hub.update(full.timestamp());
        LwwRegister<String> hasSpace = full.set("HAS SPACE", hub.now());

        assertThat(hasSpace.value()).isEqualTo("HAS SPACE");
        assertThat(full.merge(hasSpace).value()).isEqualTo("HAS SPACE");
    }

    @Test
    void receivingTheSameWriteTwiceChangesNothing() {
        LwwRegister<String> write = LwwRegister.of("FULL", new HlcTimestamp(1_000, 0, KAMAL));

        assertThat(write.merge(write)).isEqualTo(write);
        assertThat(write.merge(LwwRegister.of("FULL", new HlcTimestamp(1_000, 0, KAMAL))))
                .isEqualTo(write);
    }

    @Test
    void rejectsDifferentValuesWithTheSameTimestamp() {
        HlcTimestamp at = new HlcTimestamp(1_000, 0, KAMAL);

        assertThatThrownBy(() -> LwwRegister.of("FULL", at).merge(LwwRegister.of("HAS SPACE", at)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("same timestamp");
    }

    @Test
    void rejectsAMissingValueOrTimestamp() {
        assertThatThrownBy(() -> LwwRegister.of(null, new HlcTimestamp(1_000, 0, KAMAL)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> LwwRegister.of("FULL", null))
                .isInstanceOf(NullPointerException.class);
    }
}
