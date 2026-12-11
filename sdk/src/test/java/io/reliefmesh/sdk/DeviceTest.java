package io.reliefmesh.sdk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DeviceTest {

    private static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    private static final Duration MAX_DRIFT = Duration.ofMinutes(1);

    private final AtomicLong time = new AtomicLong(1_764_547_200_000L);
    private final InMemoryLocalStore store = new InMemoryLocalStore();
    private final Device kamal = new Device(KAMAL, store, time::get, new Random(1), MAX_DRIFT);

    @TempDir
    Path directory;

    @Test
    void aRecordCreatedOfflineIsSavedAndWaitsToBeSent() {
        RecordId id = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("location", "Kaduwela", "people", "4"));

        assertThat(kamal.get(id).orElseThrow().values()).isEqualTo(Map.of("location", "Kaduwela", "people", "4"));
        assertThat(kamal.records()).extracting(ReliefRecord::id).containsExactly(id);
        assertThat(kamal.pendingChanges()).isEqualTo(1);
    }

    @Test
    void theRecordIdCarriesTheCreationTime() {
        RecordId id = kamal.create(RecordKind.SUPPLY_NEED, Map.of());

        assertThat(id.createdAtMillis()).isEqualTo(time.get());
    }

    @Test
    void eachChangeWaitsToBeSentAsADelta() {
        RecordId id = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("location", "Kaduwela", "people", "4"));

        kamal.set(id, "people", "6");
        kamal.clear(id, "location");

        ReliefRecord record = kamal.get(id).orElseThrow();
        assertThat(record.values()).isEqualTo(Map.of("people", "6"));
        assertThat(store.outbox(10)).extracting(entry -> entry.change().fields().fields().keySet())
                .containsExactly(
                        Set.of("location", "people"),
                        Set.of("people"),
                        Set.of("location"));
    }

    @Test
    void eachChangeIsLaterThanTheLastEvenWhenTheClockGoesBack() {
        RecordId id = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        HlcTimestamp created = kamal.get(id).orElseThrow().fields().fields().get("people").timestamp();

        time.addAndGet(-60_000);
        kamal.set(id, "people", "6");

        HlcTimestamp changed = kamal.get(id).orElseThrow().fields().fields().get("people").timestamp();
        assertThat(changed.isAfter(created)).isTrue();
        assertThat(kamal.get(id).orElseThrow().get("people")).contains("6");
    }

    @Test
    void afterARestartWithAResetClockNewChangesStillWin() {
        Path file = directory.resolve("kamal.db");
        RecordId id;
        try (LocalStore before = SqliteLocalStore.open(file)) {
            Device device = new Device(KAMAL, before, () -> 1_764_547_200_000L, new Random(1), MAX_DRIFT);
            id = device.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        }

        try (LocalStore after = SqliteLocalStore.open(file)) {
            // The battery ran out and the clock restarted in 1970.
            Device device = new Device(KAMAL, after, () -> 0L, new Random(2), MAX_DRIFT);
            device.set(id, "people", "6");

            assertThat(device.get(id).orElseThrow().get("people")).contains("6");
        }
    }

    @Test
    void refusesAStoreOfAnotherDevice() {
        kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));

        assertThatThrownBy(() -> new Device(ReplicaId.of("phone-nimali"), store, time::get, new Random(1), MAX_DRIFT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsInvalidChangesAndSavesNothing() {
        RecordId id = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        RecordId unknown = RecordId.generate(time::get, new Random(99));

        assertThatThrownBy(() -> kamal.set(id, "people", "four")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> kamal.set(id, "age", "40")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> kamal.set(unknown, "people", "4"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no record");
        assertThatThrownBy(() -> kamal.create(RecordKind.MISSING_PERSON, Map.of("people", "4")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(kamal.records()).hasSize(1);
        assertThat(kamal.pendingChanges()).isEqualTo(1);
    }
}
