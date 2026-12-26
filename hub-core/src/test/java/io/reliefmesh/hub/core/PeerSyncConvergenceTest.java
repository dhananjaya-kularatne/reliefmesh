package io.reliefmesh.hub.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HybridLogicalClock;
import io.reliefmesh.model.FieldType;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.HubKnowledge;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class PeerSyncConvergenceTest {

    /**
     * Four hubs in a line take in changes while a quarter of pages between neighbours are lost.
     * A hub may never think a record is held everywhere before it is, and once every link is back,
     * every hub must hold every change and know it.
     */
    @Test
    void hubsInALineConvergeDespiteLostPages() {
        Randomized.check(random -> {
            List<District> line = new ArrayList<>();
            for (String name : List.of("hub-a", "hub-b", "hub-c", "hub-d")) {
                line.add(new District(name, random));
            }
            Map<RecordId, ReliefRecord> everyChange = new HashMap<>();

            int steps = random.nextInt(1, 80);
            for (int i = 0; i < steps; i++) {
                int at = random.nextInt(line.size());
                District district = line.get(at);
                District neighbour = line.get(at == 0 ? 1 : at == line.size() - 1 ? at - 1
                        : at + (random.nextBoolean() ? 1 : -1));
                switch (random.nextInt(4)) {
                    case 0 -> district.change(random, everyChange);
                    case 1 -> district.pullOnePage(neighbour, random);
                    case 2 -> district.catchUpOverALinkThatDrops(neighbour);
                    default -> district.catchUp(neighbour);
                }
                assertNothingHeldEverywhereTooSoon(line);
            }

            // Records move one hub a round, and what each hub holds follows a round behind.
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

            Set<ReplicaId> region = line.stream().map(district -> district.id).collect(Collectors.toSet());
            for (District district : line) {
                assertThat(district.records()).as(district.id.toString()).isEqualTo(everyChange);
                assertThat(district.sync.heldEverywhere(region)).isEqualTo(district.storage.lastPosition());
            }
        });
    }

    /** Each record a hub thinks is held everywhere is held by every other hub, as is or newer. */
    private static void assertNothingHeldEverywhereTooSoon(List<District> line) {
        Set<ReplicaId> region = line.stream().map(district -> district.id).collect(Collectors.toSet());
        for (District district : line) {
            long held = district.sync.heldEverywhere(region);
            for (StoredRecord stored : district.storage.changedAfter(0, Integer.MAX_VALUE)) {
                if (stored.position() > held) {
                    continue;
                }
                for (District other : line) {
                    ReliefRecord there = other.storage.get(stored.record().id()).orElse(null);
                    assertThat(there).as("%s at %s", stored.record().id(), other.id).isNotNull();
                    assertThat(there.merge(stored.record())).isEqualTo(there);
                }
            }
        }
    }

    private static final class District {

        final ReplicaId id;
        final InMemoryStorage storage = new InMemoryStorage();
        final Hub hub;
        final PeerSync sync;
        // A volunteer whose phone syncs with this hub.
        final HybridLogicalClock volunteer;

        District(String id, Random random) {
            this.id = ReplicaId.of(id);
            this.hub = new Hub(this.id, storage);
            this.sync = new PeerSync(this.id, storage, new InMemoryPeerCursors());
            long skewedTime = 1_764_547_200_000L + random.nextLong(-30_000, 30_001);
            this.volunteer = new HybridLogicalClock(ReplicaId.of("phone-" + id), () -> skewedTime,
                    Duration.ofSeconds(60));
        }

        /** A volunteer here creates a record, or edits one this hub already has. */
        void change(Random random, Map<RecordId, ReliefRecord> everyChange) {
            List<RecordId> known = storage.changedAfter(0, Integer.MAX_VALUE).stream()
                    .map(stored -> stored.record().id()).sorted().toList();
            ReliefRecord delta;
            if (known.isEmpty() || random.nextInt(3) == 0) {
                RecordKind kind = RecordKind.values()[random.nextInt(RecordKind.values().length)];
                String field = randomField(kind, random);
                delta = ReliefRecord.create(RecordId.generate(() -> 1_764_547_200_000L, random), kind,
                        Map.of(field, randomValue(kind, field, random)), volunteer.now());
            } else {
                ReliefRecord record = storage.get(known.get(random.nextInt(known.size()))).orElseThrow();
                String field = randomField(record.kind(), random);
                delta = random.nextInt(4) == 0
                        ? record.clearDelta(field, volunteer.now())
                        : record.setDelta(field, randomValue(record.kind(), field, random), volunteer.now());
            }
            storage.merge(List.of(delta));
            everyChange.merge(delta.id(), delta, ReliefRecord::merge);
        }

        /** Pulls one small page from a neighbour; a quarter of the pages are lost on the way. */
        void pullOnePage(District neighbour, Random random) {
            PullRequest next = sync.nextRequest(neighbour.id);
            PullResponse page = neighbour.hub.pull(new PullRequest(next.after(), random.nextInt(1, 4), next.kinds()));
            if (random.nextInt(4) != 0) {
                sync.apply(neighbour.id, page);
            }
        }

        /** The neighbour answers what it knows, then the link drops before any page arrives. */
        void catchUpOverALinkThatDrops(District neighbour) {
            PeerLink drops = new PeerLink() {
                @Override
                public PullResponse pull(PullRequest request) {
                    throw new IllegalStateException("link lost");
                }

                @Override
                public Optional<HubKnowledge> knowledge() {
                    return Optional.of(neighbour.sync.knowledge());
                }
            };
            assertThatIllegalStateException().isThrownBy(() -> sync.catchUp(neighbour.id, drops));
        }

        void catchUp(District neighbour) {
            sync.catchUp(neighbour.id, PeerLink.to(neighbour.hub, neighbour.sync));
        }

        Map<RecordId, ReliefRecord> records() {
            Map<RecordId, ReliefRecord> records = new HashMap<>();
            storage.changedAfter(0, Integer.MAX_VALUE).forEach(stored -> records.put(stored.record().id(),
                    stored.record()));
            return records;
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
