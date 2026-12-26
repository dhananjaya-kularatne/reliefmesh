package io.reliefmesh.hub.core;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.clock.HybridLogicalClock;
import io.reliefmesh.crdt.register.LwwRegister;
import io.reliefmesh.model.FieldType;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.PushRequest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class TombstoneSafetyTest {

    private static final Duration HORIZON = Duration.ofSeconds(10);
    private static final long START = 1_764_547_200_000L;

    /**
     * Four hubs in a line remove tombstones while phones send changes late, some after the horizon.
     * The hubs must agree, and every change sent in time must count as if nothing was removed.
     */
    @Test
    void removingTombstonesNeverBringsAValueBackNorSplitsTheHubs() {
        AtomicInteger removedInAll = new AtomicInteger();
        Randomized.check(300, random -> {
            AtomicLong now = new AtomicLong(START);
            List<District> line = new ArrayList<>();
            for (String name : List.of("hub-a", "hub-b", "hub-c", "hub-d")) {
                line.add(new District(name, now, random));
            }
            Set<ReplicaId> region = line.stream().map(district -> district.id).collect(Collectors.toSet());
            line.forEach(district -> district.collector = new TombstoneCollector(
                    district.sync, district.storage, region, HORIZON, now::get));
            Map<RecordId, ReliefRecord> everyChange = new HashMap<>();
            Set<HlcTimestamp> tooLate = new HashSet<>();
            List<Late> waiting = new ArrayList<>();

            int steps = random.nextInt(1, 300);
            for (int i = 0; i < steps; i++) {
                District district = line.get(random.nextInt(line.size()));
                switch (random.nextInt(6)) {
                    case 0, 1 -> {
                        ReliefRecord change = district.change(random);
                        everyChange.merge(change.id(), change, ReliefRecord::merge);
                        if (random.nextInt(3) == 0) {
                            district.push(change);
                        } else {
                            // Most wait well inside the horizon; some wait far longer.
                            boolean late = random.nextInt(5) == 0;
                            long wait = late
                                    ? random.nextLong(HORIZON.toMillis() * 3 / 2, HORIZON.toMillis() * 3)
                                    : random.nextLong(HORIZON.toMillis() / 2);
                            waiting.add(new Late(change, now.get() + wait));
                        }
                    }
                    case 2 -> district.catchUp(neighbourOf(line, district, random));
                    case 3 -> now.addAndGet(random.nextLong(HORIZON.toMillis() / 4));
                    case 4 -> removedInAll.addAndGet(district.collector.collect());
                    default -> deliverDue(waiting, now.get(), line, random, tooLate);
                }
            }

            // Send the rest, each at its own time; now and then every hub catches up and cleans.
            waiting.sort(Comparator.comparingLong(Late::sendAt));
            for (Late late : waiting) {
                now.set(Math.max(now.get(), late.sendAt()));
                if (random.nextInt(3) == 0) {
                    catchUpEverywhere(line);
                    line.forEach(district -> removedInAll.addAndGet(district.collector.collect()));
                }
                send(late.change(), now.get(), line, random, tooLate);
            }
            catchUpEverywhere(line);

            for (District district : line) {
                assertThat(district.values()).as(district.id.toString()).isEqualTo(line.getFirst().values());
            }
            everyChange.forEach((id, expected) -> expected.fields().fields().forEach((field, winner) -> {
                if (!tooLate.contains(winner.timestamp())) {
                    assertThat(line.getFirst().values().get(id).get(field))
                            .as("%s of %s", field, id).isEqualTo(winner.value());
                }
            }));
        });
        assertThat(removedInAll).as("tombstones were removed").hasPositiveValue();
    }

    private record Late(ReliefRecord change, long sendAt) {
    }

    /** Sends every change whose time has come. */
    private static void deliverDue(List<Late> waiting, long now, List<District> line, Random random,
                                   Set<HlcTimestamp> tooLate) {
        waiting.removeIf(late -> {
            if (late.sendAt() > now) {
                return false;
            }
            send(late.change(), now, line, random, tooLate);
            return true;
        });
    }

    /**
     * Sends a change to any hub, as the phone may have moved. One that arrives a horizon after it
     * was made, less a second for clock skew, may be dropped by design, so it counts as too late.
     */
    private static void send(ReliefRecord change, long now, List<District> line, Random random,
                             Set<HlcTimestamp> tooLate) {
        if (now - newest(change).wallTime() >= HORIZON.toMillis() - 1_000) {
            tooLate.add(newest(change));
        }
        line.get(random.nextInt(line.size())).push(change);
    }

    private static void catchUpEverywhere(List<District> line) {
        for (int round = 0; round < 2 * line.size(); round++) {
            for (int i = 0; i < line.size(); i++) {
                if (i > 0) {
                    line.get(i).catchUp(line.get(i - 1));
                }
                if (i < line.size() - 1) {
                    line.get(i).catchUp(line.get(i + 1));
                }
            }
        }
    }

    private static District neighbourOf(List<District> line, District district, Random random) {
        int at = line.indexOf(district);
        return line.get(at == 0 ? 1 : at == line.size() - 1 ? at - 1 : at + (random.nextBoolean() ? 1 : -1));
    }

    private static HlcTimestamp newest(ReliefRecord change) {
        return change.fields().fields().values().stream()
                .map(LwwRegister::timestamp).max(HlcTimestamp::compareTo).orElseThrow();
    }

    private static final class District {

        final ReplicaId id;
        final InMemoryStorage storage;
        final Hub hub;
        final PeerSync sync;
        final HybridLogicalClock phone;
        TombstoneCollector collector;

        District(String id, AtomicLong now, Random random) {
            this.id = ReplicaId.of(id);
            this.storage = new InMemoryStorage(now::get);
            this.hub = new Hub(this.id, storage);
            this.sync = new PeerSync(this.id, storage, new InMemoryPeerCursors());
            long skew = random.nextLong(-200, 201);
            this.phone = new HybridLogicalClock(ReplicaId.of("phone-" + id), () -> now.get() + skew,
                    Duration.ofSeconds(60));
        }

        /** A phone here creates a record, or changes one this hub has. Nothing is sent yet. */
        ReliefRecord change(Random random) {
            List<RecordId> known = storage.changedAfter(0, Integer.MAX_VALUE).stream()
                    .map(stored -> stored.record().id()).sorted().toList();
            if (known.isEmpty() || random.nextInt(8) == 0) {
                RecordKind kind = RecordKind.values()[random.nextInt(RecordKind.values().length)];
                String field = randomField(kind, random);
                return ReliefRecord.create(RecordId.generate(() -> START, random), kind,
                        Map.of(field, randomValue(kind, field, random)), phone.now());
            }
            ReliefRecord record = storage.get(known.get(random.nextInt(known.size()))).orElseThrow();
            String field = randomField(record.kind(), random);
            return random.nextInt(3) == 0
                    ? record.clearDelta(field, phone.now())
                    : record.setDelta(field, randomValue(record.kind(), field, random), phone.now());
        }

        void push(ReliefRecord change) {
            hub.push(new PushRequest(List.of(change)));
        }

        void catchUp(District neighbour) {
            sync.catchUp(neighbour.id, PeerLink.to(neighbour.hub, neighbour.sync));
        }

        Map<RecordId, Map<String, Optional<String>>> values() {
            Map<RecordId, Map<String, Optional<String>>> values = new HashMap<>();
            for (StoredRecord stored : storage.changedAfter(0, Integer.MAX_VALUE)) {
                Map<String, Optional<String>> fields = new HashMap<>();
                stored.record().kind().fields().keySet()
                        .forEach(field -> fields.put(field, stored.record().get(field)));
                values.put(stored.record().id(), fields);
            }
            return values;
        }

        // Two fields per record, so changes often meet on the same field.
        private static String randomField(RecordKind kind, Random random) {
            List<String> fields = kind.fields().keySet().stream().sorted().limit(2).toList();
            return fields.get(random.nextInt(fields.size()));
        }

        private static String randomValue(RecordKind kind, String field, Random random) {
            return kind.typeOf(field) == FieldType.COUNT
                    ? Integer.toString(random.nextInt(50))
                    : "text-" + random.nextInt(50);
        }
    }
}
