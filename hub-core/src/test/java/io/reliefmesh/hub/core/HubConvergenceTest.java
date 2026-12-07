package io.reliefmesh.hub.core;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HybridLogicalClock;
import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.model.FieldType;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.SyncLimits;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Devices sync through one hub over a connection that drops answers, and must all end up with
 * exactly the hub's records.
 */
class HubConvergenceTest {

    /**
     * Three devices with badly set clocks create and edit records while offline and now and
     * then push or pull a small batch. A quarter of the hub's answers are lost: after a lost
     * push answer the device keeps its changes and sends them again later; after a lost pull
     * answer it keeps its old cursor. At the end every device pushes everything and pulls
     * until it is up to date. Then the hub and every device must hold, for every record,
     * exactly the merge of every change ever made to it.
     */
    @Test
    void devicesConvergeThroughTheHubDespiteLostAnswers() {
        Randomized.check(random -> {
            Hub hub = new Hub(ReplicaId.of("hub-colombo"), new InMemoryStorage());
            List<Device> devices = new ArrayList<>();
            for (String name : List.of("phone-a", "phone-b", "phone-c")) {
                long skewedTime = 1_764_547_200_000L + random.nextLong(-30_000, 30_001);
                devices.add(new Device(ReplicaId.of(name), () -> skewedTime));
            }
            Map<RecordId, ReliefRecord> everyChange = new HashMap<>();

            int steps = random.nextInt(1, 60);
            for (int i = 0; i < steps; i++) {
                Device device = devices.get(random.nextInt(devices.size()));
                switch (random.nextInt(4)) {
                    case 0 -> device.change(random, everyChange);
                    case 1 -> device.edit(random, everyChange);
                    case 2 -> device.push(hub, random);
                    default -> device.pull(hub, random);
                }
            }

            for (Device device : devices) {
                device.pushEverything(hub);
            }
            for (Device device : devices) {
                device.pullUntilUpToDate(hub);
            }

            Device reader = new Device(ReplicaId.of("phone-reader"), () -> 0L);
            reader.pullUntilUpToDate(hub);
            assertThat(reader.records).isEqualTo(everyChange);
            for (Device device : devices) {
                assertThat(device.records).isEqualTo(everyChange);
            }
        });
    }

    /** A volunteer's device: its records, its outbox of unsent changes and its cursor. */
    private static final class Device {

        private final HybridLogicalClock clock;
        private final PhysicalClock physicalClock;
        private final Map<RecordId, ReliefRecord> records = new HashMap<>();
        private final List<ReliefRecord> outbox = new ArrayList<>();
        private Optional<Cursor> cursor = Optional.empty();

        Device(ReplicaId id, PhysicalClock physicalClock) {
            this.physicalClock = physicalClock;
            this.clock = new HybridLogicalClock(id, physicalClock, Duration.ofSeconds(60));
        }

        /** Creates a new record with one field set. */
        void change(Random random, Map<RecordId, ReliefRecord> everyChange) {
            RecordKind kind = RecordKind.values()[random.nextInt(RecordKind.values().length)];
            String field = randomField(kind, random);
            ReliefRecord created = ReliefRecord.create(RecordId.generate(physicalClock, random), kind,
                    Map.of(field, randomValue(kind, field, random)), clock.now());
            apply(created, everyChange);
        }

        /** Sets or clears a field of a record this device has, or creates one if it has none. */
        void edit(Random random, Map<RecordId, ReliefRecord> everyChange) {
            if (records.isEmpty()) {
                change(random, everyChange);
                return;
            }
            List<RecordId> ids = records.keySet().stream().sorted().toList();
            ReliefRecord record = records.get(ids.get(random.nextInt(ids.size())));
            String field = randomField(record.kind(), random);
            ReliefRecord delta = random.nextInt(4) == 0
                    ? record.clearDelta(field, clock.now())
                    : record.setDelta(field, randomValue(record.kind(), field, random), clock.now());
            apply(delta, everyChange);
        }

        private void apply(ReliefRecord delta, Map<RecordId, ReliefRecord> everyChange) {
            records.merge(delta.id(), delta, ReliefRecord::merge);
            outbox.add(delta);
            everyChange.merge(delta.id(), delta, ReliefRecord::merge);
        }

        /** Pushes the oldest few changes; a quarter of the answers are lost. */
        void push(Hub hub, Random random) {
            if (outbox.isEmpty()) {
                return;
            }
            int count = random.nextInt(1, Math.min(outbox.size(), 5) + 1);
            hub.push(new PushRequest(outbox.subList(0, count)));
            if (random.nextInt(4) == 0) {
                return;
            }
            outbox.subList(0, count).clear();
        }

        /** Pulls a small page; a quarter of the answers are lost. */
        void pull(Hub hub, Random random) {
            PullResponse response = hub.pull(request(random.nextInt(1, 6)));
            if (random.nextInt(4) == 0) {
                return;
            }
            receive(response);
        }

        void pushEverything(Hub hub) {
            while (!outbox.isEmpty()) {
                int count = Math.min(outbox.size(), SyncLimits.MAX_RECORDS_PER_MESSAGE);
                hub.push(new PushRequest(outbox.subList(0, count)));
                outbox.subList(0, count).clear();
            }
        }

        void pullUntilUpToDate(Hub hub) {
            PullResponse response;
            do {
                response = hub.pull(request(3));
                receive(response);
            } while (response.hasMore());
        }

        private PullRequest request(int limit) {
            return cursor.map(at -> PullRequest.after(at, limit)).orElseGet(() -> PullRequest.first(limit));
        }

        private void receive(PullResponse response) {
            for (ReliefRecord record : response.records()) {
                records.merge(record.id(), record, ReliefRecord::merge);
            }
            cursor = Optional.of(response.cursor());
        }

        private static String randomField(RecordKind kind, Random random) {
            List<String> fields = kind.fields().keySet().stream().sorted().toList();
            return fields.get(random.nextInt(fields.size()));
        }

        private static String randomValue(RecordKind kind, String field, Random random) {
            return kind.typeOf(field) == FieldType.COUNT
                    ? Integer.toString(random.nextInt(50))
                    : "text-" + random.nextInt(50);
        }
    }
}
