package io.reliefmesh.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.map.LwwMap;
import io.reliefmesh.crdt.register.LwwRegister;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ReliefRecordTest {

    private static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    private static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");
    private static final RecordId ID = RecordId.generate(() -> 1_764_547_200_000L, new Random(1));

    private static HlcTimestamp at(long wallTime, ReplicaId replica) {
        return new HlcTimestamp(wallTime, 0, replica);
    }

    private static ReliefRecord rescue() {
        return ReliefRecord.create(ID, RecordKind.RESCUE_REQUEST,
                Map.of("location", "Kaduwela", "people", "4", "situation", "roof"), at(1_000, KAMAL));
    }

    @Test
    void anEmptyRecordHasNoValues() {
        ReliefRecord record = ReliefRecord.empty(ID, RecordKind.SHELTER_STATUS);

        assertThat(record.values()).isEmpty();
        assertThat(record.get("name")).isEmpty();
    }

    @Test
    void aCreatedRecordHoldsItsValues() {
        ReliefRecord record = rescue();

        assertThat(record.values())
                .isEqualTo(Map.of("location", "Kaduwela", "people", "4", "situation", "roof"));
        assertThat(record.get("people")).contains("4");
        assertThat(record.get("status")).isEmpty();
    }

    @Test
    void setChangesAField() {
        ReliefRecord record = rescue().set("people", "6", at(2_000, NIMALI));

        assertThat(record.get("people")).contains("6");
    }

    @Test
    void clearRemovesAField() {
        ReliefRecord record = rescue().clear("situation", at(2_000, NIMALI));

        assertThat(record.get("situation")).isEmpty();
        assertThat(record.values()).doesNotContainKey("situation");
    }

    @Test
    void aDeltaHoldsOnlyTheChange() {
        ReliefRecord delta = rescue().setDelta("people", "6", at(2_000, NIMALI));

        assertThat(delta.id()).isEqualTo(ID);
        assertThat(delta.kind()).isEqualTo(RecordKind.RESCUE_REQUEST);
        assertThat(delta.values()).isEqualTo(Map.of("people", "6"));
    }

    @Test
    void changesToDifferentFieldsAtTheSameTimeAreBothKept() {
        ReliefRecord shared = rescue();

        ReliefRecord kamals = shared.set("people", "6", at(2_000, KAMAL));
        ReliefRecord nimalis = shared.set("situation", "water rising", at(2_000, NIMALI));

        assertThat(kamals.merge(nimalis).values())
                .containsEntry("people", "6")
                .containsEntry("situation", "water rising");
    }

    @Test
    void ofTwoChangesToTheSameFieldTheLaterWins() {
        ReliefRecord shared = rescue();

        ReliefRecord kamals = shared.set("people", "6", at(2_000, KAMAL));
        ReliefRecord nimalis = shared.set("people", "5", at(2_500, NIMALI));

        assertThat(kamals.merge(nimalis).get("people")).contains("5");
        assertThat(nimalis.merge(kamals).get("people")).contains("5");
    }

    @Test
    void rejectsAFieldTheKindDoesNotHave() {
        assertThatThrownBy(() -> rescue().set("peple", "6", at(2_000, KAMAL)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no field \"peple\"");
        assertThatThrownBy(() -> rescue().clear("age", at(2_000, KAMAL)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rescue().get("age"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAValueTheFieldDoesNotAllow() {
        assertThatThrownBy(() -> rescue().set("people", "six", at(2_000, KAMAL)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not a valid count");
    }

    @Test
    void rejectsAnInvalidRecordReceivedFromElsewhere() {
        LwwMap<String, String> badFields = new LwwMap<>(
                Map.of("people", LwwRegister.of(Optional.of("six"), at(1_000, KAMAL))));

        assertThatThrownBy(() -> new ReliefRecord(ID, RecordKind.RESCUE_REQUEST, badFields))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cannotMergeTwoDifferentRecords() {
        RecordId otherId = RecordId.generate(() -> 1_764_547_200_000L, new Random(2));
        ReliefRecord other = ReliefRecord.empty(otherId, RecordKind.RESCUE_REQUEST);

        assertThatThrownBy(() -> rescue().merge(other))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("different records");
    }

    @Test
    void cannotMergeCopiesThatDisagreeOnTheKind() {
        ReliefRecord asShelter = ReliefRecord.empty(ID, RecordKind.SHELTER_STATUS);

        assertThatThrownBy(() -> rescue().merge(asShelter))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RESCUE_REQUEST here and a SHELTER_STATUS");
    }
}
