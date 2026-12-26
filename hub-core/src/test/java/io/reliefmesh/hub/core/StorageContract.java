package io.reliefmesh.hub.core;

import static io.reliefmesh.hub.core.TestRecords.KAMAL;
import static io.reliefmesh.hub.core.TestRecords.NIMALI;
import static io.reliefmesh.hub.core.TestRecords.at;
import static io.reliefmesh.hub.core.TestRecords.id;
import static io.reliefmesh.hub.core.TestRecords.rescue;
import static io.reliefmesh.hub.core.TestRecords.supply;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The behaviour every {@link Storage} must have. Each implementation's test extends this. */
public abstract class StorageContract {

    private final AtomicLong now = new AtomicLong(10_000);
    private Storage storage;

    /** Returns a new, empty storage that notes when records change with {@code clock}. */
    protected abstract Storage newStorage(PhysicalClock clock);

    @BeforeEach
    public void createStorage() {
        storage = newStorage(now::get);
    }

    @Test
    public void startsEmpty() {
        assertThat(storage.lastPosition()).isZero();
        assertThat(storage.changedAfter(0, 10)).isEmpty();
        assertThat(storage.get(id(1))).isEmpty();
    }

    @Test
    public void storesANewRecordAtTheNextPosition() {
        storage.merge(List.of(rescue(1)));

        assertThat(storage.get(id(1))).contains(rescue(1));
        assertThat(storage.lastPosition()).isEqualTo(1);
        assertThat(storage.changedAfter(0, 10)).containsExactly(new StoredRecord(rescue(1), 1));
    }

    @Test
    public void mergesAChangeIntoTheStoredRecord() {
        storage.merge(List.of(rescue(1)));

        storage.merge(List.of(rescue(1).setDelta("situation", "roof", at(2_000, NIMALI))));

        ReliefRecord stored = storage.get(id(1)).orElseThrow();
        assertThat(stored.get("people")).contains("4");
        assertThat(stored.get("situation")).contains("roof");
    }

    @Test
    public void aChangedRecordMovesToTheEndOfTheSequence() {
        storage.merge(List.of(rescue(1), rescue(2)));

        storage.merge(List.of(rescue(1).setDelta("people", "6", at(2_000, NIMALI))));

        List<StoredRecord> changed = storage.changedAfter(0, 10);
        assertThat(changed).extracting(stored -> stored.record().id()).containsExactly(id(2), id(1));
        assertThat(changed).extracting(StoredRecord::position).containsExactly(2L, 3L);
    }

    @Test
    public void aChangeThatAltersNothingGetsNoNewPosition() {
        storage.merge(List.of(rescue(1)));

        storage.merge(List.of(rescue(1)));

        assertThat(storage.lastPosition()).isEqualTo(1);
        assertThat(storage.changedAfter(0, 10)).containsExactly(new StoredRecord(rescue(1), 1));
    }

    @Test
    public void aRecordChangedTwiceInOneBatchGetsOnePosition() {
        ReliefRecord created = rescue(1);
        ReliefRecord edited = created.setDelta("people", "6", at(2_000, KAMAL));

        storage.merge(List.of(created, edited));

        assertThat(storage.lastPosition()).isEqualTo(1);
        assertThat(storage.get(id(1)).orElseThrow().get("people")).contains("6");
    }

    @Test
    public void positionsFollowTheOrderOfTheBatch() {
        storage.merge(List.of(rescue(3), rescue(1), rescue(2)));

        assertThat(storage.changedAfter(0, 10))
                .extracting(stored -> stored.record().id())
                .containsExactly(id(3), id(1), id(2));
    }

    @Test
    public void returnsOnlyWhatChangedAfterAPosition() {
        storage.merge(List.of(rescue(1), rescue(2), rescue(3)));

        assertThat(storage.changedAfter(1, 10))
                .extracting(StoredRecord::position)
                .containsExactly(2L, 3L);
        assertThat(storage.changedAfter(3, 10)).isEmpty();
    }

    @Test
    public void returnsAtMostTheLimit() {
        storage.merge(List.of(rescue(1), rescue(2), rescue(3)));

        assertThat(storage.changedAfter(0, 2))
                .extracting(StoredRecord::position)
                .containsExactly(1L, 2L);
    }

    @Test
    public void returnsOnlyTheRequestedKinds() {
        storage.merge(List.of(rescue(1), supply(2), rescue(3), supply(4)));

        assertThat(storage.changedAfter(0, 10, Set.of(RecordKind.RESCUE_REQUEST)))
                .extracting(StoredRecord::position)
                .containsExactly(1L, 3L);
        assertThat(storage.changedAfter(1, 1, Set.of(RecordKind.SUPPLY_NEED)))
                .extracting(StoredRecord::position)
                .containsExactly(2L);
        assertThat(storage.changedAfter(0, 10, Set.of(RecordKind.MISSING_PERSON))).isEmpty();
        assertThatThrownBy(() -> storage.changedAfter(0, 10, Set.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void storesNothingFromABatchWithAChangeThatCannotBeMerged() {
        storage.merge(List.of(rescue(1)));
        ReliefRecord wrongKind = ReliefRecord.empty(id(1), RecordKind.SHELTER_STATUS);

        assertThatThrownBy(() -> storage.merge(List.of(rescue(2), wrongKind)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(storage.get(id(2))).isEmpty();
        assertThat(storage.lastPosition()).isEqualTo(1);
    }

    @Test
    public void rejectsANegativePositionOrALimitBelowOne() {
        assertThatThrownBy(() -> storage.changedAfter(-1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.changedAfter(0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    /** Stores rescue(1) with "people" cleared at 2_000, at the clock's current time. */
    private void storeWithPeopleCleared() {
        storage.merge(List.of(rescue(1)));
        storage.merge(List.of(rescue(1).clearDelta("people", at(2_000, NIMALI))));
    }

    private boolean hasEntry(String field) {
        return storage.get(id(1)).orElseThrow().fields().fields().containsKey(field);
    }

    @Test
    public void removesTombstonesFromARecordUnchangedSinceTheCutOff() {
        storeWithPeopleCleared();
        ReliefRecord before = storage.get(id(1)).orElseThrow();

        assertThat(storage.removeTombstones(2, 10_001, 10)).isEqualTo(1);

        assertThat(hasEntry("people")).isFalse();
        assertThat(storage.get(id(1)).orElseThrow().values()).isEqualTo(before.values());
        assertThat(storage.lastPosition()).isEqualTo(2);
        assertThat(storage.changedAfter(0, 10)).extracting(StoredRecord::position).containsExactly(2L);
    }

    @Test
    public void keepsTombstonesOfARecordThatChangedAtOrAfterTheCutOff() {
        storeWithPeopleCleared();

        assertThat(storage.removeTombstones(2, 10_000, 10)).isZero();

        assertThat(hasEntry("people")).isTrue();
    }

    @Test
    public void notesTheTimeOfTheLatestChange() {
        storage.merge(List.of(rescue(1).clearDelta("people", at(2_000, NIMALI))));
        now.set(20_000);
        storage.merge(List.of(rescue(1).setDelta("situation", "roof", at(3_000, NIMALI))));

        assertThat(storage.removeTombstones(2, 15_000, 10)).isZero();
        assertThat(storage.removeTombstones(2, 20_001, 10)).isEqualTo(1);
    }

    @Test
    public void keepsTombstonesOfRecordsAfterThePosition() {
        storage.merge(List.of(rescue(1).clearDelta("people", at(2_000, NIMALI))));
        storage.merge(List.of(rescue(2).clearDelta("people", at(2_000, NIMALI))));

        assertThat(storage.removeTombstones(1, 10_001, 10)).isEqualTo(1);

        assertThat(storage.get(id(1)).orElseThrow().fields().fields()).doesNotContainKey("people");
        assertThat(storage.get(id(2)).orElseThrow().fields().fields()).containsKey("people");
    }

    @Test
    public void removesFromAtMostTheLimitOfRecordsLowestPositionFirst() {
        for (int seed = 1; seed <= 3; seed++) {
            storage.merge(List.of(rescue(seed).clearDelta("people", at(2_000, NIMALI))));
        }
        storage.merge(List.of(rescue(4)));

        assertThat(storage.removeTombstones(4, 10_001, 2)).isEqualTo(2);
        assertThat(storage.get(id(3)).orElseThrow().fields().fields()).containsKey("people");
        assertThat(storage.removeTombstones(4, 10_001, 2)).isEqualTo(1);
        assertThat(storage.removeTombstones(4, 10_001, 2)).isZero();
    }

    @Test
    public void ignoresARemovedTombstoneArrivingAgain() {
        storeWithPeopleCleared();
        storage.removeTombstones(2, 10_001, 10);

        storage.merge(List.of(rescue(1).clearDelta("people", at(2_000, NIMALI))), Source.HUB);
        storage.merge(List.of(rescue(1).clearDelta("people", at(2_000, NIMALI))), Source.DEVICE);

        assertThat(hasEntry("people")).isFalse();
        assertThat(storage.lastPosition()).isEqualTo(2);
    }

    @Test
    public void ignoresAnOldValueFromADeviceForARemovedField() {
        storeWithPeopleCleared();
        storage.removeTombstones(2, 10_001, 10);

        storage.merge(List.of(rescue(1).setDelta("people", "9", at(1_500, KAMAL))), Source.DEVICE);

        assertThat(storage.get(id(1)).orElseThrow().get("people")).isEmpty();
        assertThat(storage.lastPosition()).isEqualTo(2);
    }

    @Test
    public void takesAnOldValueFromAnotherHubWhichHeldTheTombstone() {
        storeWithPeopleCleared();
        storage.removeTombstones(2, 10_001, 10);

        storage.merge(List.of(rescue(1).setDelta("people", "9", at(1_500, KAMAL))), Source.HUB);

        assertThat(storage.get(id(1)).orElseThrow().get("people")).contains("9");
    }

    @Test
    public void takesNewerChangesToARemovedField() {
        storeWithPeopleCleared();
        storage.removeTombstones(2, 10_001, 10);

        storage.merge(List.of(rescue(1).setDelta("people", "2", at(2_001, KAMAL))), Source.DEVICE);

        assertThat(storage.get(id(1)).orElseThrow().get("people")).contains("2");
        assertThat(storage.lastPosition()).isEqualTo(3);
    }

    @Test
    public void takesOldChangesToFieldsTheRecordStillHas() {
        storeWithPeopleCleared();
        storage.removeTombstones(2, 10_001, 10);

        storage.merge(List.of(rescue(1).setDelta("location", "Malabe", at(1_500, KAMAL))), Source.DEVICE);

        assertThat(storage.get(id(1)).orElseThrow().get("location")).contains("Malabe");
    }

    @Test
    public void remembersTheNewestTombstoneEverRemoved() {
        storage.merge(List.of(rescue(1).clearDelta("people", at(4_000, NIMALI))));
        storage.removeTombstones(1, 10_001, 10);
        storage.merge(List.of(rescue(1).setDelta("situation", "roof", at(2_500, KAMAL))), Source.HUB);
        storage.merge(List.of(rescue(1).clearDelta("situation", at(3_000, KAMAL))), Source.HUB);
        storage.removeTombstones(3, 10_001, 10);

        storage.merge(List.of(rescue(1).setDelta("people", "9", at(3_500, KAMAL))), Source.DEVICE);

        assertThat(storage.get(id(1)).orElseThrow().get("people")).isEmpty();
    }
}
