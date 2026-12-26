package io.reliefmesh.sdk;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.InMemoryStorage;
import io.reliefmesh.model.Priority;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.SyncLimits;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** A device must not keep a value whose tombstone the hub removed while the device was away. */
class DeviceResyncTest {

    private static final Duration MAX_DRIFT = Duration.ofMinutes(1);
    private static final long START = 1_764_547_200_000L;
    private static final ReplicaId KADUWELA = ReplicaId.of("hub-kaduwela");
    private static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");

    private final InMemoryStorage kaduwelaStorage = new InMemoryStorage(() -> START);
    private final DirectTransport kaduwela = new DirectTransport(new Hub(KADUWELA, kaduwelaStorage));
    private final InMemoryStorage malabeStorage = new InMemoryStorage(() -> START);
    private final DirectTransport malabe = new DirectTransport(new Hub(ReplicaId.of("hub-malabe"), malabeStorage));

    private final AtomicLong kamalTime = new AtomicLong(START);
    private final InMemoryLocalStore kamalStore = new InMemoryLocalStore();
    private final Device kamal = new Device(ReplicaId.of("phone-kamal"), kamalStore, kamalTime::get,
            new Random(1), MAX_DRIFT);

    /** Kamal reports four people and syncs, so his phone holds the record. */
    private RecordId kamalReports() {
        RecordId id = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("location", "Kaduwela", "people", "4"));
        kamal.sync(kaduwela);
        return id;
    }

    /** At {@code storage}, someone clears the people count, then the hub removes the tombstone. */
    private static void clearedAndCleanedUp(InMemoryStorage storage, ReliefRecord record) {
        storage.merge(List.of(record, record.clearDelta("people", new HlcTimestamp(START + 60_000, 0, NIMALI))));
        assertThat(storage.removeTombstones(storage.lastPosition(), Long.MAX_VALUE, 10)).isEqualTo(1);
    }

    @Test
    void aDeviceAwayTooLongDownloadsEverythingAgain() {
        RecordId id = kamalReports();
        clearedAndCleanedUp(kaduwelaStorage, kamal.get(id).orElseThrow());
        kamalTime.addAndGet(SyncLimits.RESYNC_AFTER.plusMinutes(1).toMillis());

        kamal.sync(kaduwela);

        assertThat(kamal.get(id).orElseThrow().get("people")).isEmpty();
        assertThat(kamal.get(id).orElseThrow().get("location")).contains("Kaduwela");
    }

    @Test
    void aDeviceBackSoonPullsOnlyWhatChanged() {
        kamalReports();
        kamal.create(RecordKind.SUPPLY_NEED, Map.of("item", "water"));
        kamal.sync(kaduwela);
        kamalTime.addAndGet(SyncLimits.RESYNC_AFTER.minusMinutes(1).toMillis());
        RecordId later = kamal.create(RecordKind.SUPPLY_NEED, Map.of("item", "rice"));

        SyncResult result = kamal.sync(kaduwela);

        assertThat(result).isEqualTo(new SyncResult(1, 1));
        assertThat(kamal.records()).hasSize(3);
        assertThat(kamal.get(later)).isPresent();
    }

    @Test
    void aDeviceThatMovesToAnotherHubStartsOver() {
        RecordId id = kamalReports();
        clearedAndCleanedUp(malabeStorage, kamal.get(id).orElseThrow());

        kamal.sync(malabe);

        assertThat(kamal.get(id).orElseThrow().get("people")).isEmpty();
        assertThat(kamalStore.cursor(Priority.URGENT).orElseThrow().hub()).isEqualTo(ReplicaId.of("hub-malabe"));
    }

    @Test
    void aStoreThatHasPulledButNotNotedWhenStartsOver() {
        // As a store upgraded from an older version looks: a cursor, but no time of the last pull.
        ReliefRecord stale = ReliefRecord.create(RecordId.generate(() -> START, new Random(7)),
                RecordKind.RESCUE_REQUEST, Map.of("people", "4"), new HlcTimestamp(START, 0, NIMALI));
        kamalStore.applyPulled(Priority.URGENT, List.of(stale), new Cursor(KADUWELA, 1));
        clearedAndCleanedUp(kaduwelaStorage, stale);

        kamal.sync(kaduwela);

        assertThat(kamal.get(stale.id()).orElseThrow().get("people")).isEmpty();
        assertThat(kamalStore.lastPulled()).contains(START);
    }

    @Test
    void notesWhenEachFinishedPullBegan() {
        assertThat(kamalStore.lastPulled()).isEmpty();

        kamalReports();
        kamalTime.addAndGet(5_000);
        kamal.sync(kaduwela);

        assertThat(kamalStore.lastPulled()).contains(START + 5_000);
    }
}
