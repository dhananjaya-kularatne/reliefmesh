package io.reliefmesh.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.CrdtLaws;
import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.clock.HybridLogicalClock;
import io.reliefmesh.crdt.map.LwwMap;
import io.reliefmesh.crdt.register.LwwRegister;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ReliefRecordPropertiesTest {

    private static final List<ReplicaId> REPLICAS =
            List.of(ReplicaId.of("a"), ReplicaId.of("b"), ReplicaId.of("c"));
    private static final RecordId ID = RecordId.generate(() -> 1_764_547_200_000L, new Random(1));
    private static final RecordKind KIND = RecordKind.RESCUE_REQUEST;
    private static final List<String> FIELDS = List.copyOf(KIND.fields().keySet());

    @Test
    void mergeIsCommutative() {
        CrdtLaws.assertCommutative(ReliefRecordPropertiesTest::randomRecord);
    }

    @Test
    void mergeIsAssociative() {
        CrdtLaws.assertAssociative(ReliefRecordPropertiesTest::randomRecord);
    }

    @Test
    void mergeIsIdempotent() {
        CrdtLaws.assertIdempotent(ReliefRecordPropertiesTest::randomRecord);
    }

    /**
     * Devices with badly set clocks set and clear fields of the same record, sometimes after
     * receiving some of the others' changes, and send every change as a delta. Two receivers
     * get every delta, each in its own random order and some twice. Both must end up identical
     * to merging every device's final copy.
     */
    @Test
    void receiversConvergeWhateverTheOrder() {
        Randomized.check(random -> {
            Map<ReplicaId, HybridLogicalClock> clocks = new HashMap<>();
            Map<ReplicaId, ReliefRecord> copies = new HashMap<>();
            for (ReplicaId replica : REPLICAS) {
                long skewedTime = 1_000_000 + random.nextLong(-30_000, 30_001);
                clocks.put(replica, new HybridLogicalClock(replica, () -> skewedTime, Duration.ofSeconds(60)));
                copies.put(replica, ReliefRecord.empty(ID, KIND));
            }
            List<ReliefRecord> sent = new ArrayList<>();

            int changes = random.nextInt(1, 40);
            for (int i = 0; i < changes; i++) {
                ReplicaId replica = REPLICAS.get(random.nextInt(REPLICAS.size()));
                HybridLogicalClock clock = clocks.get(replica);
                ReliefRecord copy = copies.get(replica);
                if (!sent.isEmpty() && random.nextInt(3) == 0) {
                    ReliefRecord received = sent.get(random.nextInt(sent.size()));
                    received.fields().fields().values().forEach(register -> clock.update(register.timestamp()));
                    copy = copy.merge(received);
                }
                String field = FIELDS.get(random.nextInt(FIELDS.size()));
                ReliefRecord delta = random.nextInt(5) < 4
                        ? copy.setDelta(field, randomValue(field, random), clock.now())
                        : copy.clearDelta(field, clock.now());
                copies.put(replica, copy.merge(delta));
                sent.add(delta);
            }

            ReliefRecord everything = ReliefRecord.empty(ID, KIND);
            for (ReliefRecord copy : copies.values()) {
                everything = everything.merge(copy);
            }

            assertThat(receive(sent, random)).isEqualTo(everything);
            assertThat(receive(sent, random)).isEqualTo(everything);
        });
    }

    /** Delivers every delta in a random order, some of them twice, and merges them. */
    private static ReliefRecord receive(List<ReliefRecord> deltas, Random random) {
        List<ReliefRecord> delivered = new ArrayList<>(deltas);
        for (ReliefRecord delta : deltas) {
            if (random.nextInt(3) == 0) {
                delivered.add(delta);
            }
        }
        Collections.shuffle(delivered, random);

        ReliefRecord result = ReliefRecord.empty(ID, KIND);
        for (ReliefRecord delta : delivered) {
            result = result.merge(delta);
        }
        return result;
    }

    private static String randomValue(String field, Random random) {
        return KIND.typeOf(field) == FieldType.COUNT
                ? Integer.toString(random.nextInt(100))
                : "text-" + random.nextInt(100);
    }

    /**
     * A copy of the record with random fields written at timestamps from a small range, so that
     * equal timestamps occur often. What was written, a value or a clear, is derived from the
     * field and the timestamp, because in the real system one timestamp always belongs to
     * exactly one write.
     */
    private static ReliefRecord randomRecord(Random random) {
        Map<String, LwwRegister<Optional<String>>> fields = new HashMap<>();
        for (String field : FIELDS) {
            if (random.nextBoolean()) {
                HlcTimestamp timestamp = new HlcTimestamp(
                        random.nextInt(4), random.nextInt(3), REPLICAS.get(random.nextInt(REPLICAS.size())));
                fields.put(field, LwwRegister.of(writtenAt(field, timestamp), timestamp));
            }
        }
        return new ReliefRecord(ID, KIND, new LwwMap<>(fields));
    }

    private static Optional<String> writtenAt(String field, HlcTimestamp timestamp) {
        int code = Math.floorMod((field + timestamp).hashCode(), 1_000);
        if (code % 4 == 0) {
            return Optional.empty();
        }
        return Optional.of(KIND.typeOf(field) == FieldType.COUNT ? Integer.toString(code) : "written-" + code);
    }
}
