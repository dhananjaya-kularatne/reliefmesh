package io.reliefmesh.hub.core;

import static io.reliefmesh.hub.core.TestRecords.KAMAL;
import static io.reliefmesh.hub.core.TestRecords.NIMALI;
import static io.reliefmesh.hub.core.TestRecords.at;
import static io.reliefmesh.hub.core.TestRecords.id;
import static io.reliefmesh.hub.core.TestRecords.rescue;
import static io.reliefmesh.hub.core.TestRecords.supply;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.model.Priority;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import java.util.List;
import org.junit.jupiter.api.Test;

class HubTest {

    private static final ReplicaId COLOMBO = ReplicaId.of("hub-colombo");

    private final Hub hub = new Hub(COLOMBO, new InMemoryStorage());

    @Test
    void aRecordPushedByOneDeviceReachesAnother() {
        hub.push(new PushRequest(List.of(rescue(1))));

        PullResponse nimalis = hub.pull(PullRequest.first(100));

        assertThat(nimalis.records()).containsExactly(rescue(1));
        assertThat(nimalis.cursor()).isEqualTo(new Cursor(COLOMBO, 1));
        assertThat(nimalis.hasMore()).isFalse();
    }

    @Test
    void urgentAndRoutineRecordsArePulledWithTheirOwnCursors() {
        hub.push(new PushRequest(List.of(supply(1), rescue(2), supply(3))));

        PullResponse urgent = hub.pull(PullRequest.first(100).only(Priority.URGENT.kinds()));
        PullResponse routine = hub.pull(PullRequest.first(100).only(Priority.ROUTINE.kinds()));

        assertThat(urgent.records()).containsExactly(rescue(2));
        assertThat(urgent.cursor()).isEqualTo(new Cursor(COLOMBO, 2));
        assertThat(routine.records()).containsExactly(supply(1), supply(3));
        assertThat(routine.cursor()).isEqualTo(new Cursor(COLOMBO, 3));

        hub.push(new PushRequest(List.of(rescue(4))));
        assertThat(hub.pull(PullRequest.after(urgent.cursor(), 100).only(Priority.URGENT.kinds())).records())
                .containsExactly(rescue(4));
        assertThat(hub.pull(PullRequest.after(routine.cursor(), 100).only(Priority.ROUTINE.kinds())).records())
                .isEmpty();
    }

    @Test
    void thePushResponseCountsTheChanges() {
        assertThat(hub.push(new PushRequest(List.of(rescue(1), rescue(2)))).accepted()).isEqualTo(2);
    }

    @Test
    void aPullReturnsOnlyWhatChangedAfterTheCursor() {
        hub.push(new PushRequest(List.of(rescue(1))));
        Cursor cursor = hub.pull(PullRequest.first(100)).cursor();
        hub.push(new PushRequest(List.of(rescue(2))));

        PullResponse next = hub.pull(PullRequest.after(cursor, 100));

        assertThat(next.records()).containsExactly(rescue(2));
        assertThat(next.cursor()).isEqualTo(new Cursor(COLOMBO, 2));
    }

    @Test
    void anUpToDateDeviceGetsNothingAndKeepsItsCursor() {
        hub.push(new PushRequest(List.of(rescue(1))));
        Cursor cursor = hub.pull(PullRequest.first(100)).cursor();

        PullResponse next = hub.pull(PullRequest.after(cursor, 100));

        assertThat(next.records()).isEmpty();
        assertThat(next.cursor()).isEqualTo(cursor);
        assertThat(next.hasMore()).isFalse();
    }

    @Test
    void aLongListComesInPages() {
        hub.push(new PushRequest(List.of(rescue(1), rescue(2), rescue(3), rescue(4), rescue(5))));

        PullResponse first = hub.pull(PullRequest.first(2));
        PullResponse second = hub.pull(PullRequest.after(first.cursor(), 2));
        PullResponse third = hub.pull(PullRequest.after(second.cursor(), 2));

        assertThat(first.records()).extracting(ReliefRecord::id).containsExactly(id(1), id(2));
        assertThat(first.hasMore()).isTrue();
        assertThat(second.records()).extracting(ReliefRecord::id).containsExactly(id(3), id(4));
        assertThat(second.hasMore()).isTrue();
        assertThat(third.records()).extracting(ReliefRecord::id).containsExactly(id(5));
        assertThat(third.hasMore()).isFalse();
    }

    @Test
    void aPageThatEndsExactlyAtTheLastChangeHasNoMore() {
        hub.push(new PushRequest(List.of(rescue(1), rescue(2))));

        assertThat(hub.pull(PullRequest.first(2)).hasMore()).isFalse();
    }

    @Test
    void pushingTheSameChangesAgainIsHarmless() {
        PushRequest push = new PushRequest(List.of(rescue(1)));
        hub.push(push);
        Cursor cursor = hub.pull(PullRequest.first(100)).cursor();

        hub.push(push);

        assertThat(hub.pull(PullRequest.first(100)).records()).containsExactly(rescue(1));
        assertThat(hub.pull(PullRequest.after(cursor, 100)).records()).isEmpty();
    }

    @Test
    void changesFromTwoDevicesToTheSameRecordAreBothKept() {
        ReliefRecord shared = rescue(1);
        hub.push(new PushRequest(List.of(shared)));

        hub.push(new PushRequest(List.of(shared.setDelta("people", "6", at(2_000, KAMAL)))));
        hub.push(new PushRequest(List.of(shared.setDelta("situation", "roof", at(2_000, NIMALI)))));

        ReliefRecord received = hub.pull(PullRequest.first(100)).records().getFirst();
        assertThat(received.get("people")).contains("6");
        assertThat(received.get("situation")).contains("roof");
    }

    @Test
    void aCursorFromAnotherHubGetsEverything() {
        hub.push(new PushRequest(List.of(rescue(1), rescue(2))));

        PullResponse response = hub.pull(PullRequest.after(new Cursor(ReplicaId.of("hub-gampaha"), 2), 100));

        assertThat(response.records()).hasSize(2);
        assertThat(response.cursor()).isEqualTo(new Cursor(COLOMBO, 2));
    }

    @Test
    void aRejectedPushStoresNothing() {
        hub.push(new PushRequest(List.of(rescue(1))));
        ReliefRecord wrongKind = ReliefRecord.empty(id(1), RecordKind.MISSING_PERSON);

        assertThatThrownBy(() -> hub.push(new PushRequest(List.of(rescue(2), wrongKind))))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(hub.pull(PullRequest.first(100)).records()).containsExactly(rescue(1));
    }
}
