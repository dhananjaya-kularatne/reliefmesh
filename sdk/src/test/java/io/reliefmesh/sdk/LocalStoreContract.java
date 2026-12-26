package io.reliefmesh.sdk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.model.Priority;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The behaviour every {@link LocalStore} must have. Each implementation's test extends this. */
abstract class LocalStoreContract {

    static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");
    static final ReplicaId COLOMBO = ReplicaId.of("hub-colombo");

    LocalStore store;

    /** Returns a new, empty store. */
    abstract LocalStore newStore();

    @BeforeEach
    void createStore() {
        store = newStore();
    }

    @AfterEach
    void closeStore() {
        store.close();
    }

    static RecordId id(long seed) {
        return RecordId.generate(() -> 1_764_547_200_000L, new Random(seed));
    }

    static HlcTimestamp at(long wallTime, ReplicaId replica) {
        return new HlcTimestamp(wallTime, 0, replica);
    }

    static ReliefRecord rescue(long seed) {
        return ReliefRecord.create(id(seed), RecordKind.RESCUE_REQUEST,
                Map.of("location", "Kaduwela", "people", "4"), at(1_000, KAMAL));
    }

    static ReliefRecord supply(long seed) {
        return ReliefRecord.create(id(seed), RecordKind.SUPPLY_NEED,
                Map.of("location", "Kaduwela", "item", "water"), at(1_000, KAMAL));
    }

    @Test
    void startsEmpty() {
        assertThat(store.records()).isEmpty();
        assertThat(store.outbox(10)).isEmpty();
        assertThat(store.outboxSize()).isZero();
        assertThat(store.cursor(Priority.URGENT)).isEmpty();
        assertThat(store.cursor(Priority.ROUTINE)).isEmpty();
        assertThat(store.lastIssued()).isEmpty();
        assertThat(store.get(id(1))).isEmpty();
    }

    @Test
    void aLocalChangeIsStoredAndQueuedToSend() {
        store.applyLocal(rescue(1));

        assertThat(store.get(id(1))).contains(rescue(1));
        assertThat(store.outbox(10)).containsExactly(new OutboxEntry(1, rescue(1)));
        assertThat(store.outboxSize()).isEqualTo(1);
    }

    @Test
    void aLocalChangeIsMergedIntoItsRecord() {
        store.applyLocal(rescue(1));
        ReliefRecord edit = rescue(1).setDelta("people", "6", at(2_000, KAMAL));

        store.applyLocal(edit);

        assertThat(store.get(id(1)).orElseThrow().get("people")).contains("6");
        assertThat(store.get(id(1)).orElseThrow().get("location")).contains("Kaduwela");
        assertThat(store.outbox(10)).extracting(OutboxEntry::change).containsExactly(rescue(1), edit);
    }

    @Test
    void theOutboxGivesTheOldestChangesFirst() {
        store.applyLocal(rescue(1));
        store.applyLocal(rescue(2));
        store.applyLocal(rescue(3));

        assertThat(store.outbox(2)).extracting(OutboxEntry::sequence).containsExactly(1L, 2L);
    }

    @Test
    void urgentChangesLeaveTheOutboxFirst() {
        store.applyLocal(supply(1));
        store.applyLocal(rescue(2));
        store.applyLocal(supply(3));
        store.applyLocal(rescue(4));

        assertThat(store.outbox(3)).extracting(OutboxEntry::sequence).containsExactly(2L, 4L, 1L);
    }

    @Test
    void acknowledgingRemovesOnlyTheConfirmedChanges() {
        store.applyLocal(rescue(1));
        store.applyLocal(rescue(2));
        store.applyLocal(rescue(3));

        store.acknowledge(List.of(1L, 3L));

        assertThat(store.outbox(10)).containsExactly(new OutboxEntry(2, rescue(2)));
        assertThat(store.outboxSize()).isEqualTo(1);
    }

    @Test
    void sequencesAreNeverReused() {
        store.applyLocal(rescue(1));
        store.acknowledge(List.of(1L));

        store.applyLocal(rescue(2));

        assertThat(store.outbox(10)).extracting(OutboxEntry::sequence).containsExactly(2L);
    }

    @Test
    void pulledRecordsAndTheCursorAreSaved() {
        store.applyPulled(Priority.URGENT, List.of(rescue(1), rescue(2)), new Cursor(COLOMBO, 2));

        assertThat(store.records()).containsExactlyInAnyOrder(rescue(1), rescue(2));
        assertThat(store.cursor(Priority.URGENT)).contains(new Cursor(COLOMBO, 2));
        assertThat(store.outbox(10)).isEmpty();
    }

    @Test
    void eachPriorityKeepsItsOwnCursor() {
        store.applyPulled(Priority.URGENT, List.of(rescue(1)), new Cursor(COLOMBO, 5));
        store.applyPulled(Priority.ROUTINE, List.of(supply(2)), new Cursor(COLOMBO, 3));
        store.applyPulled(Priority.URGENT, List.of(), new Cursor(COLOMBO, 7));

        assertThat(store.cursor(Priority.URGENT)).contains(new Cursor(COLOMBO, 7));
        assertThat(store.cursor(Priority.ROUTINE)).contains(new Cursor(COLOMBO, 3));
    }

    @Test
    void pulledRecordsKeepChangesNotYetSent() {
        store.applyLocal(rescue(1).setDelta("situation", "roof", at(2_000, KAMAL)));

        store.applyPulled(Priority.URGENT, List.of(rescue(1).setDelta("people", "6", at(2_000, NIMALI))),
                new Cursor(COLOMBO, 1));

        ReliefRecord record = store.get(id(1)).orElseThrow();
        assertThat(record.get("situation")).contains("roof");
        assertThat(record.get("people")).contains("6");
        assertThat(store.outboxSize()).isEqualTo(1);
    }

    @Test
    void lastIssuedIsTheLatestLocalTimestamp() {
        store.applyLocal(rescue(1).setDelta("people", "6", at(5_000, KAMAL)));
        store.applyLocal(rescue(1).setDelta("situation", "roof", at(3_000, KAMAL)));
        store.applyPulled(Priority.URGENT, List.of(rescue(2).setDelta("people", "2", at(9_000, NIMALI))),
                new Cursor(COLOMBO, 1));

        assertThat(store.lastIssued()).contains(at(5_000, KAMAL));
    }

    @Test
    void recordsAreOrderedById() {
        List<RecordId> ids = List.of(id(1), id(2), id(3), id(4));
        for (RecordId id : ids.reversed()) {
            store.applyLocal(ReliefRecord.empty(id, RecordKind.SUPPLY_NEED));
        }

        assertThat(store.records()).extracting(ReliefRecord::id).containsExactlyElementsOf(ids.stream().sorted().toList());
    }

    @Test
    void aLocalChangeThatCannotBeMergedStoresNothing() {
        store.applyLocal(rescue(1));
        ReliefRecord wrongKind = ReliefRecord.empty(id(1), RecordKind.SHELTER_STATUS);

        assertThatThrownBy(() -> store.applyLocal(wrongKind)).isInstanceOf(IllegalArgumentException.class);

        assertThat(store.get(id(1))).contains(rescue(1));
        assertThat(store.outboxSize()).isEqualTo(1);
    }

    @Test
    void aPullThatCannotBeMergedStoresNothing() {
        store.applyLocal(rescue(1));
        ReliefRecord wrongKind = ReliefRecord.empty(id(1), RecordKind.SHELTER_STATUS);

        assertThatThrownBy(() -> store.applyPulled(Priority.URGENT, List.of(rescue(2), wrongKind),
                new Cursor(COLOMBO, 2)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(store.get(id(2))).isEmpty();
        assertThat(store.cursor(Priority.URGENT)).isEmpty();
    }

    @Test
    void notesWhenTheLastFinishedPullBegan() {
        assertThat(store.lastPulled()).isEmpty();

        store.pulled(9_000);
        store.pulled(12_000);

        assertThat(store.lastPulled()).contains(12_000L);
    }

    @Test
    void aResetDropsWhatWasPulledButKeepsChangesNotYetSent() {
        store.applyPulled(Priority.URGENT, List.of(rescue(1), rescue(2)), new Cursor(COLOMBO, 2));
        store.applyPulled(Priority.ROUTINE, List.of(supply(3)), new Cursor(COLOMBO, 3));
        ReliefRecord change = rescue(1).setDelta("situation", "roof", at(2_000, KAMAL));
        store.applyLocal(change);

        store.reset(15_000);

        assertThat(store.records()).containsExactly(change);
        assertThat(store.cursor(Priority.URGENT)).isEmpty();
        assertThat(store.cursor(Priority.ROUTINE)).isEmpty();
        assertThat(store.outbox(10)).extracting(OutboxEntry::change).containsExactly(change);
        assertThat(store.lastPulled()).contains(15_000L);
    }
}
