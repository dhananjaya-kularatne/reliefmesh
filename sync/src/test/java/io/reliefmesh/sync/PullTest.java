package io.reliefmesh.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PullTest {

    private static final ReplicaId COLOMBO = ReplicaId.of("hub-colombo");
    private static final ReplicaId GAMPAHA = ReplicaId.of("hub-gampaha");

    @Test
    void aFirstPullStartsFromTheBeginning() {
        PullRequest pull = PullRequest.first(100);

        assertThat(pull.after()).isEmpty();
        assertThat(pull.positionFor(COLOMBO)).isZero();
    }

    @Test
    void aLaterPullContinuesFromItsCursor() {
        PullRequest pull = PullRequest.after(new Cursor(COLOMBO, 17), 100);

        assertThat(pull.positionFor(COLOMBO)).isEqualTo(17);
    }

    @Test
    void aPullWithAnotherHubsCursorStartsFromTheBeginning() {
        PullRequest pull = PullRequest.after(new Cursor(COLOMBO, 17), 100);

        assertThat(pull.positionFor(GAMPAHA)).isZero();
    }

    @Test
    void aPullAsksForEveryKindUnlessLimited() {
        PullRequest pull = PullRequest.after(new Cursor(COLOMBO, 17), 100);

        assertThat(pull.kinds()).containsExactlyInAnyOrder(RecordKind.values());
        assertThat(pull.only(Set.of(RecordKind.RESCUE_REQUEST)).kinds()).containsExactly(RecordKind.RESCUE_REQUEST);
        assertThat(pull.only(Set.of(RecordKind.RESCUE_REQUEST)).positionFor(COLOMBO)).isEqualTo(17);
    }

    @Test
    void rejectsAPullForNoKind() {
        assertThatThrownBy(() -> PullRequest.first(100).only(Set.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("kind");
    }

    @Test
    void rejectsALimitOutOfRange() {
        assertThat(PullRequest.first(1).limit()).isEqualTo(1);
        assertThat(PullRequest.first(SyncLimits.MAX_RECORDS_PER_MESSAGE).limit())
                .isEqualTo(SyncLimits.MAX_RECORDS_PER_MESSAGE);

        assertThatThrownBy(() -> PullRequest.first(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limit");
        assertThatThrownBy(() -> PullRequest.first(SyncLimits.MAX_RECORDS_PER_MESSAGE + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aResponseCarriesRecordsAndWhereToContinue() {
        List<ReliefRecord> records = Records.rescues(2);
        Cursor cursor = new Cursor(COLOMBO, 19);

        PullResponse response = new PullResponse(records, cursor, true);

        assertThat(response.records()).isEqualTo(records);
        assertThat(response.cursor()).isEqualTo(cursor);
        assertThat(response.hasMore()).isTrue();
    }

    @Test
    void anEmptyResponseMeansTheDeviceIsUpToDate() {
        PullResponse response = new PullResponse(List.of(), new Cursor(COLOMBO, 19), false);

        assertThat(response.records()).isEmpty();
    }

    @Test
    void rejectsAResponseThatPromisesMoreButCarriesNothing() {
        assertThatThrownBy(() -> new PullResponse(List.of(), new Cursor(COLOMBO, 19), true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must carry records");
    }

    @Test
    void rejectsAResponseWithTheSameRecordTwice() {
        ReliefRecord record = Records.rescue(1);

        assertThatThrownBy(() -> new PullResponse(List.of(record, record), new Cursor(COLOMBO, 19), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("appears twice");
    }

    @Test
    void rejectsAResponseOverTheLimit() {
        List<ReliefRecord> tooMany = Records.rescues(SyncLimits.MAX_RECORDS_PER_MESSAGE + 1);

        assertThatThrownBy(() -> new PullResponse(tooMany, new Cursor(COLOMBO, 2_000), true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
