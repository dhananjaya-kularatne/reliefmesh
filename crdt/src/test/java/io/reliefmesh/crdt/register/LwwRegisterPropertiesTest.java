package io.reliefmesh.crdt.register;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.CrdtLaws;
import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.clock.HybridLogicalClock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class LwwRegisterPropertiesTest {

    private static final List<ReplicaId> REPLICAS =
            List.of(ReplicaId.of("a"), ReplicaId.of("b"), ReplicaId.of("c"));

    @Test
    void mergeIsCommutative() {
        CrdtLaws.assertCommutative(LwwRegisterPropertiesTest::randomRegister);
    }

    @Test
    void mergeIsAssociative() {
        CrdtLaws.assertAssociative(LwwRegisterPropertiesTest::randomRegister);
    }

    @Test
    void mergeIsIdempotent() {
        CrdtLaws.assertIdempotent(LwwRegisterPropertiesTest::randomRegister);
    }

    @Test
    void mergeKeepsTheLaterTimestamp() {
        Randomized.check(random -> {
            LwwRegister<String> a = randomRegister(random);
            LwwRegister<String> b = randomRegister(random);

            HlcTimestamp later = a.timestamp().isAfter(b.timestamp()) ? a.timestamp() : b.timestamp();
            assertThat(a.merge(b).timestamp()).isEqualTo(later);
        });
    }

    /**
     * Replicas with badly set clocks write to the same register. Two receivers get every write,
     * each in its own random order and some writes twice. Both must end with the same value:
     * the write with the latest timestamp.
     */
    @Test
    void receiversConvergeOnTheLatestWriteWhateverTheOrder() {
        Randomized.check(random -> {
            List<HybridLogicalClock> clocks = new ArrayList<>();
            for (ReplicaId replica : REPLICAS) {
                long skewedTime = 1_000_000 + random.nextLong(-30_000, 30_001);
                clocks.add(new HybridLogicalClock(replica, () -> skewedTime, Duration.ofSeconds(60)));
            }

            List<LwwRegister<String>> writes = new ArrayList<>();
            int count = random.nextInt(1, 20);
            for (int i = 0; i < count; i++) {
                HybridLogicalClock clock = clocks.get(random.nextInt(clocks.size()));
                writes.add(LwwRegister.of("status-" + i, clock.now()));
            }

            LwwRegister<String> first = receive(writes, random);
            LwwRegister<String> second = receive(writes, random);

            LwwRegister<String> latest =
                    Collections.max(writes, Comparator.comparing(LwwRegister::timestamp));
            assertThat(first).isEqualTo(latest);
            assertThat(second).isEqualTo(latest);
        });
    }

    /** Delivers every write in a random order, some of them twice, and merges them. */
    private static LwwRegister<String> receive(List<LwwRegister<String>> writes, Random random) {
        List<LwwRegister<String>> delivered = new ArrayList<>(writes);
        for (LwwRegister<String> write : writes) {
            if (random.nextInt(3) == 0) {
                delivered.add(write);
            }
        }
        Collections.shuffle(delivered, random);

        LwwRegister<String> result = delivered.get(0);
        for (LwwRegister<String> write : delivered) {
            result = result.merge(write);
        }
        return result;
    }

    /**
     * A register with a timestamp from a small range, so that equal wall times, equal counters
     * and identical timestamps occur often. The value is derived from the timestamp, because in
     * the real system one timestamp always belongs to exactly one write.
     */
    private static LwwRegister<String> randomRegister(Random random) {
        HlcTimestamp timestamp = new HlcTimestamp(
                random.nextInt(4), random.nextInt(3), REPLICAS.get(random.nextInt(REPLICAS.size())));
        return LwwRegister.of("value-written-at-" + timestamp, timestamp);
    }
}
