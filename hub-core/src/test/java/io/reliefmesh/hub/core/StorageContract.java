package io.reliefmesh.hub.core;

import static io.reliefmesh.hub.core.TestRecords.KAMAL;
import static io.reliefmesh.hub.core.TestRecords.NIMALI;
import static io.reliefmesh.hub.core.TestRecords.at;
import static io.reliefmesh.hub.core.TestRecords.id;
import static io.reliefmesh.hub.core.TestRecords.rescue;
import static io.reliefmesh.hub.core.TestRecords.supply;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The behaviour every {@link Storage} must have. Each implementation's test extends this. */
public abstract class StorageContract {

    private Storage storage;

    /** Returns a new, empty storage. */
    protected abstract Storage newStorage();

    @BeforeEach
    public void createStorage() {
        storage = newStorage();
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
}
