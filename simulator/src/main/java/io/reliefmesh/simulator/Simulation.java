package io.reliefmesh.simulator;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.InMemoryStorage;
import io.reliefmesh.hub.core.StoredRecord;
import io.reliefmesh.model.FieldType;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sdk.Device;
import io.reliefmesh.sdk.InMemoryLocalStore;
import io.reliefmesh.sdk.SyncTransport;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Phones in one district going offline and online, changing records and syncing with an in-memory
 * hub, on a simulated clock. Single-threaded, so a seed always replays the same run.
 */
public final class Simulation {

    private static final long START = 1_764_547_200_000L;
    private static final Duration MAX_DRIFT = Duration.ofMinutes(1);
    private static final String[] WORDS = {
        "Kaduwela", "Kelaniya", "Biyagama", "Kolonnawa", "water", "rice", "blankets", "medicine",
        "open", "in progress", "done", "roof", "flooded road", "school hall"};

    private final Scenario scenario;
    private final Random random;
    private final AtomicLong now = new AtomicLong(START);
    private final InMemoryStorage storage = new InMemoryStorage();
    private final SyncTransport hub;
    private final List<Phone> phones = new ArrayList<>();

    private int recordsCreated;
    private int changes;
    private int syncs;
    private int largestOutbox;
    private long minutesWithSignal;

    private Simulation(Scenario scenario) {
        this.scenario = scenario;
        this.random = new Random(scenario.seed());
        Hub district = new Hub(ReplicaId.of("hub-district"), storage);
        this.hub = new SyncTransport() {
            @Override
            public PushResponse push(PushRequest request) {
                return district.push(request);
            }

            @Override
            public PullResponse pull(PullRequest request) {
                return district.pull(request);
            }
        };
        for (int i = 1; i <= scenario.phones(); i++) {
            phones.add(new Phone(i));
        }
    }

    /** Runs {@code scenario}, then lets every phone reconnect and checks they all agree. */
    public static Report run(Scenario scenario) {
        return new Simulation(scenario).run();
    }

    private Report run() {
        for (int minute = 0; minute < scenario.minutes(); minute++) {
            now.addAndGet(Duration.ofMinutes(1).toMillis());
            for (Phone phone : phones) {
                phone.liveOneMinute();
            }
        }
        // The network comes back: everyone sends what they have, then everyone receives the rest.
        for (Phone phone : phones) {
            phone.sync();
        }
        for (Phone phone : phones) {
            phone.sync();
        }
        List<ReliefRecord> atHub = storage.changedAfter(0, Integer.MAX_VALUE).stream()
                .map(StoredRecord::record)
                .sorted(Comparator.comparing(ReliefRecord::id))
                .toList();
        boolean converged = phones.stream().allMatch(phone -> phone.device.pendingChanges() == 0
                && phone.device.records().stream().sorted(Comparator.comparing(ReliefRecord::id)).toList().equals(atHub));
        double signalShare = (double) minutesWithSignal / ((long) scenario.phones() * scenario.minutes());
        return new Report(scenario.phones(), scenario.minutes(), recordsCreated, changes, syncs, atHub.size(),
                largestOutbox, signalShare, converged);
    }

    /** A real {@link Device} with a clock a few seconds off and a signal that comes and goes. */
    private final class Phone {

        private final Device device;
        private boolean hasSignal = true;

        Phone(int number) {
            long skew = random.nextLong(-20_000, 20_001);
            device = new Device(ReplicaId.of("phone-%05d".formatted(number)), new InMemoryLocalStore(),
                    () -> now.get() + skew, new Random(random.nextLong()), MAX_DRIFT);
        }

        void liveOneMinute() {
            hasSignal = hasSignal
                    ? random.nextDouble() >= scenario.loseSignalChance()
                    : random.nextDouble() < scenario.regainSignalChance();
            if (random.nextDouble() < scenario.changeChance()) {
                change();
            }
            largestOutbox = Math.max(largestOutbox, device.pendingChanges());
            if (hasSignal) {
                minutesWithSignal++;
                // Sync when there is something to send, and now and then to receive.
                if (device.pendingChanges() > 0 || random.nextDouble() < 0.2) {
                    sync();
                }
            }
        }

        void change() {
            List<ReliefRecord> known = device.records();
            if (known.isEmpty() || random.nextDouble() < 0.3) {
                RecordKind kind = RecordKind.values()[random.nextInt(RecordKind.values().length)];
                Map<String, String> values = new HashMap<>();
                for (int i = random.nextInt(1, 4); i > 0; i--) {
                    String field = randomField(kind);
                    values.put(field, randomValue(kind.typeOf(field)));
                }
                device.create(kind, values);
                recordsCreated++;
            } else {
                ReliefRecord record = known.get(random.nextInt(known.size()));
                RecordId id = record.id();
                String field = randomField(record.kind());
                if (random.nextDouble() < 0.1) {
                    device.clear(id, field);
                } else {
                    device.set(id, field, randomValue(record.kind().typeOf(field)));
                }
            }
            changes++;
        }

        void sync() {
            device.sync(hub);
            syncs++;
        }
    }

    private String randomField(RecordKind kind) {
        List<String> fields = kind.fields().keySet().stream().sorted().toList();
        return fields.get(random.nextInt(fields.size()));
    }

    private String randomValue(FieldType type) {
        return type == FieldType.COUNT ? Integer.toString(random.nextInt(500)) : WORDS[random.nextInt(WORDS.length)];
    }
}
