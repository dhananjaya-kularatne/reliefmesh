package io.reliefmesh.sync.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.clock.VersionVector;
import io.reliefmesh.model.FieldType;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.HubKnowledge;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import io.reliefmesh.sync.grpc.v1.Field;
import io.reliefmesh.sync.grpc.v1.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SyncProtosTest {

    private static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    private static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");
    private static final ReplicaId COLOMBO = ReplicaId.of("hub-colombo");

    private static ReliefRecord rescue(long seed) {
        RecordId id = RecordId.generate(() -> 1_764_547_200_000L, new Random(seed));
        return ReliefRecord.create(id, RecordKind.RESCUE_REQUEST,
                Map.of("location", "Kaduwela", "people", "4"), new HlcTimestamp(1_000, 0, KAMAL));
    }

    @Test
    void aRecordSurvivesTheRoundTrip() {
        ReliefRecord record = rescue(1)
                .set("situation", "roof", new HlcTimestamp(2_000, 3, NIMALI))
                .clear("location", new HlcTimestamp(2_500, 0, NIMALI));

        assertThat(SyncProtos.fromProto(SyncProtos.toProto(record))).isEqualTo(record);
    }

    @Test
    void aClearedFieldIsSentWithoutAValue() {
        ReliefRecord record = rescue(1).clear("location", new HlcTimestamp(2_500, 0, NIMALI));

        Field location = SyncProtos.toProto(record).getFieldsList().stream()
                .filter(field -> field.getName().equals("location"))
                .findFirst()
                .orElseThrow();

        assertThat(location.hasValue()).isFalse();
        assertThat(location.getTimestamp().getWallTime()).isEqualTo(2_500);
    }

    @Test
    void theSameRecordAlwaysBecomesTheSameBytes() {
        ReliefRecord record = rescue(1).set("situation", "roof", new HlcTimestamp(2_000, 0, NIMALI));

        assertThat(SyncProtos.toProto(record).toByteArray()).isEqualTo(SyncProtos.toProto(record).toByteArray());
        assertThat(SyncProtos.toProto(record).getFieldsList())
                .extracting(Field::getName)
                .containsExactly("location", "people", "situation");
    }

    @Test
    void everyKindOfRecordSurvivesTheRoundTrip() {
        for (RecordKind kind : RecordKind.values()) {
            ReliefRecord record = ReliefRecord.empty(rescue(1).id(), kind);

            assertThat(SyncProtos.fromProto(SyncProtos.toProto(record))).isEqualTo(record);
        }
    }

    @Test
    void messagesSurviveTheRoundTrip() {
        PushRequest push = new PushRequest(List.of(rescue(1), rescue(2)));
        PushResponse pushed = new PushResponse(2);
        PullRequest first = PullRequest.first(100);
        PullRequest later = PullRequest.after(new Cursor(COLOMBO, 17), 50);
        PullRequest urgent = later.only(Set.of(RecordKind.RESCUE_REQUEST, RecordKind.MISSING_PERSON));
        PullResponse pulled = new PullResponse(List.of(rescue(1)), new Cursor(COLOMBO, 18), true);

        assertThat(SyncProtos.fromProto(SyncProtos.toProto(push))).isEqualTo(push);
        assertThat(SyncProtos.fromProto(SyncProtos.toProto(pushed))).isEqualTo(pushed);
        assertThat(SyncProtos.fromProto(SyncProtos.toProto(first))).isEqualTo(first);
        assertThat(SyncProtos.fromProto(SyncProtos.toProto(later))).isEqualTo(later);
        assertThat(SyncProtos.fromProto(SyncProtos.toProto(urgent))).isEqualTo(urgent);
        assertThat(SyncProtos.fromProto(SyncProtos.toProto(pulled))).isEqualTo(pulled);
    }

    @Test
    void aPullWithNoKindsFromAnOlderDeviceAsksForEveryKind() {
        io.reliefmesh.sync.grpc.v1.PullRequest proto =
                io.reliefmesh.sync.grpc.v1.PullRequest.newBuilder().setLimit(100).build();

        assertThat(SyncProtos.fromProto(proto).kinds()).containsExactlyInAnyOrder(RecordKind.values());
    }

    @Test
    void rejectsAPullForAnUnknownKind() {
        io.reliefmesh.sync.grpc.v1.PullRequest proto = io.reliefmesh.sync.grpc.v1.PullRequest.newBuilder()
                .setLimit(100)
                .addKinds(io.reliefmesh.sync.grpc.v1.RecordKind.RECORD_KIND_UNSPECIFIED)
                .build();

        assertThatThrownBy(() -> SyncProtos.fromProto(proto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no known kind");
    }

    @Test
    void randomRecordsSurviveTheRoundTrip() {
        Randomized.check(random -> {
            RecordKind kind = RecordKind.values()[random.nextInt(RecordKind.values().length)];
            ReliefRecord record = ReliefRecord.empty(RecordId.generate(() -> random.nextLong(0, 1L << 48), random), kind);
            List<String> fields = new ArrayList<>(kind.fields().keySet());
            for (int i = 0; i < random.nextInt(8); i++) {
                String field = fields.get(random.nextInt(fields.size()));
                HlcTimestamp at = new HlcTimestamp(random.nextLong(0, 1L << 50), random.nextInt(1_000),
                        random.nextBoolean() ? KAMAL : NIMALI);
                String value = kind.typeOf(field) == FieldType.COUNT
                        ? Integer.toString(random.nextInt(1_000_000))
                        : "text " + random.nextInt() + " ශ්‍රී ලංකා";
                record = random.nextInt(4) == 0 ? record.clear(field, at) : record.set(field, value, at);
            }

            assertThat(SyncProtos.fromProto(SyncProtos.toProto(record))).isEqualTo(record);
        });
    }

    @Test
    void rejectsARecordWithoutAKnownKind() {
        io.reliefmesh.sync.grpc.v1.Record proto = SyncProtos.toProto(rescue(1)).toBuilder()
                .setKind(io.reliefmesh.sync.grpc.v1.RecordKind.RECORD_KIND_UNSPECIFIED)
                .build();

        assertThatThrownBy(() -> SyncProtos.fromProto(proto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no known kind");
    }

    @Test
    void rejectsAMalformedId() {
        io.reliefmesh.sync.grpc.v1.Record proto = SyncProtos.toProto(rescue(1)).toBuilder().setId("not-a-uuid").build();

        assertThatThrownBy(() -> SyncProtos.fromProto(proto)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAFieldWithoutATimestamp() {
        io.reliefmesh.sync.grpc.v1.Record proto = SyncProtos.toProto(rescue(1)).toBuilder()
                .addFields(Field.newBuilder().setName("situation").setValue("roof"))
                .build();

        assertThatThrownBy(() -> SyncProtos.fromProto(proto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no timestamp");
    }

    @Test
    void rejectsAFieldNamedTwice() {
        Field people = Field.newBuilder()
                .setName("people")
                .setValue("9")
                .setTimestamp(Timestamp.newBuilder().setWallTime(5_000).setReplica("phone-x"))
                .build();
        io.reliefmesh.sync.grpc.v1.Record proto = SyncProtos.toProto(rescue(1)).toBuilder().addFields(people).build();

        assertThatThrownBy(() -> SyncProtos.fromProto(proto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("appears twice");
    }

    @Test
    void rejectsWhatTheJavaTypesReject() {
        io.reliefmesh.sync.grpc.v1.Record badValue = SyncProtos.toProto(rescue(1)).toBuilder()
                .setFields(0, Field.newBuilder()
                        .setName("people")
                        .setValue("four")
                        .setTimestamp(Timestamp.newBuilder().setWallTime(1_000).setReplica("phone-kamal")))
                .build();
        io.reliefmesh.sync.grpc.v1.PullRequest zeroLimit = io.reliefmesh.sync.grpc.v1.PullRequest.newBuilder().build();
        io.reliefmesh.sync.grpc.v1.PullResponse noCursor = io.reliefmesh.sync.grpc.v1.PullResponse.newBuilder().build();

        assertThatThrownBy(() -> SyncProtos.fromProto(badValue)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SyncProtos.fromProto(zeroLimit)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SyncProtos.fromProto(noCursor))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cursor");
        assertThatThrownBy(() -> SyncProtos.fromProto(io.reliefmesh.sync.grpc.v1.PushRequest.getDefaultInstance()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one change");
    }

    @Test
    void whatAHubKnowsSurvivesTheRoundTrip() {
        ReplicaId gampaha = ReplicaId.of("hub-gampaha");
        HubKnowledge knowledge = new HubKnowledge(COLOMBO, Map.of(
                COLOMBO, VersionVector.of(Map.of(COLOMBO, 40L, gampaha, 12L)),
                gampaha, VersionVector.of(Map.of(COLOMBO, 35L))));

        assertThat(SyncProtos.fromProto(SyncProtos.toProto(knowledge))).isEqualTo(knowledge);
    }

    @Test
    void aHubThatKnowsNothingYetSendsOnlyItsName() {
        HubKnowledge knowledge = new HubKnowledge(COLOMBO, Map.of());

        assertThat(SyncProtos.toProto(knowledge).getHoldsCount()).isZero();
        assertThat(SyncProtos.fromProto(SyncProtos.toProto(knowledge))).isEqualTo(knowledge);
    }
}
