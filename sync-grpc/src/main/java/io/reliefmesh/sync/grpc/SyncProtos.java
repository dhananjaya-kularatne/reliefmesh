package io.reliefmesh.sync.grpc;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.clock.VersionVector;
import io.reliefmesh.crdt.map.LwwMap;
import io.reliefmesh.crdt.register.LwwRegister;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Converts sync messages to and from Protobuf. Invalid messages throw {@link
 * IllegalArgumentException}.
 */
public final class SyncProtos {

    private SyncProtos() {
    }

    // Records

    public static io.reliefmesh.sync.grpc.v1.Record toProto(ReliefRecord record) {
        io.reliefmesh.sync.grpc.v1.Record.Builder proto = io.reliefmesh.sync.grpc.v1.Record.newBuilder()
                .setId(record.id().toString())
                .setKind(toProto(record.kind()));
        // Sorted, so the same record always becomes the same bytes.
        new TreeMap<>(record.fields().fields()).forEach((name, register) -> {
            Field.Builder field = Field.newBuilder()
                    .setName(name)
                    .setTimestamp(toProto(register.timestamp()));
            register.value().ifPresent(field::setValue);
            proto.addFields(field);
        });
        return proto.build();
    }

    public static ReliefRecord fromProto(io.reliefmesh.sync.grpc.v1.Record proto) {
        RecordId id = RecordId.parse(proto.getId());
        RecordKind kind = fromProto(proto.getKind(), "record " + id);
        Map<String, LwwRegister<Optional<String>>> fields = new HashMap<>();
        for (Field field : proto.getFieldsList()) {
            if (!field.hasTimestamp()) {
                throw new IllegalArgumentException("field \"" + field.getName() + "\" of " + id + " has no timestamp");
            }
            Optional<String> value = field.hasValue() ? Optional.of(field.getValue()) : Optional.empty();
            LwwRegister<Optional<String>> register = LwwRegister.of(value, fromProto(field.getTimestamp()));
            if (fields.put(field.getName(), register) != null) {
                throw new IllegalArgumentException("field \"" + field.getName() + "\" of " + id + " appears twice");
            }
        }
        return new ReliefRecord(id, kind, new LwwMap<>(fields));
    }

    private static RecordKind fromProto(io.reliefmesh.sync.grpc.v1.RecordKind proto, String what) {
        return switch (proto) {
            case RESCUE_REQUEST -> RecordKind.RESCUE_REQUEST;
            case SHELTER_STATUS -> RecordKind.SHELTER_STATUS;
            case SUPPLY_NEED -> RecordKind.SUPPLY_NEED;
            case MISSING_PERSON -> RecordKind.MISSING_PERSON;
            case RECORD_KIND_UNSPECIFIED, UNRECOGNIZED ->
                    throw new IllegalArgumentException(what + " has no known kind");
        };
    }

    private static io.reliefmesh.sync.grpc.v1.RecordKind toProto(RecordKind kind) {
        return io.reliefmesh.sync.grpc.v1.RecordKind.valueOf(kind.name());
    }

    static Timestamp toProto(HlcTimestamp timestamp) {
        return Timestamp.newBuilder()
                .setWallTime(timestamp.wallTime())
                .setLogical(timestamp.logical())
                .setReplica(timestamp.replica().value())
                .build();
    }

    static HlcTimestamp fromProto(Timestamp proto) {
        return new HlcTimestamp(proto.getWallTime(), proto.getLogical(), ReplicaId.of(proto.getReplica()));
    }

    // Cursors

    public static io.reliefmesh.sync.grpc.v1.Cursor toProto(Cursor cursor) {
        return io.reliefmesh.sync.grpc.v1.Cursor.newBuilder()
                .setHub(cursor.hub().value())
                .setPosition(cursor.position())
                .build();
    }

    public static Cursor fromProto(io.reliefmesh.sync.grpc.v1.Cursor proto) {
        return new Cursor(ReplicaId.of(proto.getHub()), proto.getPosition());
    }

    public static io.reliefmesh.sync.grpc.v1.KnowledgeResponse toProto(HubKnowledge knowledge) {
        io.reliefmesh.sync.grpc.v1.KnowledgeResponse.Builder proto =
                io.reliefmesh.sync.grpc.v1.KnowledgeResponse.newBuilder().setHub(knowledge.hub().value());
        knowledge.holds().forEach((holder, positions) -> {
            io.reliefmesh.sync.grpc.v1.HubHolds.Builder holds =
                    io.reliefmesh.sync.grpc.v1.HubHolds.newBuilder().setHub(holder.value());
            positions.counters().forEach(
                    (origin, position) -> holds.addPositions(toProto(new Cursor(origin, position))));
            proto.addHolds(holds);
        });
        return proto.build();
    }

    public static HubKnowledge fromProto(io.reliefmesh.sync.grpc.v1.KnowledgeResponse proto) {
        Map<ReplicaId, VersionVector> holds = new HashMap<>();
        for (io.reliefmesh.sync.grpc.v1.HubHolds holder : proto.getHoldsList()) {
            Map<ReplicaId, Long> positions = new HashMap<>();
            for (io.reliefmesh.sync.grpc.v1.Cursor position : holder.getPositionsList()) {
                Cursor cursor = fromProto(position);
                positions.merge(cursor.hub(), cursor.position(), Long::max);
            }
            holds.merge(ReplicaId.of(holder.getHub()), VersionVector.of(positions), VersionVector::merge);
        }
        return new HubKnowledge(ReplicaId.of(proto.getHub()), holds);
    }

    // Push

    public static io.reliefmesh.sync.grpc.v1.PushRequest toProto(PushRequest request) {
        return io.reliefmesh.sync.grpc.v1.PushRequest.newBuilder()
                .addAllChanges(request.changes().stream().map(SyncProtos::toProto).toList())
                .build();
    }

    public static PushRequest fromProto(io.reliefmesh.sync.grpc.v1.PushRequest proto) {
        return new PushRequest(records(proto.getChangesList()));
    }

    public static io.reliefmesh.sync.grpc.v1.PushResponse toProto(PushResponse response) {
        return io.reliefmesh.sync.grpc.v1.PushResponse.newBuilder().setAccepted(response.accepted()).build();
    }

    public static PushResponse fromProto(io.reliefmesh.sync.grpc.v1.PushResponse proto) {
        return new PushResponse(proto.getAccepted());
    }

    // Pull

    public static io.reliefmesh.sync.grpc.v1.PullRequest toProto(PullRequest request) {
        io.reliefmesh.sync.grpc.v1.PullRequest.Builder proto =
                io.reliefmesh.sync.grpc.v1.PullRequest.newBuilder().setLimit(request.limit());
        request.after().ifPresent(cursor -> proto.setAfter(toProto(cursor)));
        // Sorted, so the same request always becomes the same bytes.
        request.kinds().stream().sorted().forEach(kind -> proto.addKinds(toProto(kind)));
        return proto.build();
    }

    public static PullRequest fromProto(io.reliefmesh.sync.grpc.v1.PullRequest proto) {
        Optional<Cursor> after = proto.hasAfter() ? Optional.of(fromProto(proto.getAfter())) : Optional.empty();
        Set<RecordKind> kinds = proto.getKindsList().isEmpty()
                ? Set.of(RecordKind.values())
                : proto.getKindsList().stream().map(kind -> fromProto(kind, "a pull")).collect(Collectors.toSet());
        return new PullRequest(after, proto.getLimit(), kinds);
    }

    public static io.reliefmesh.sync.grpc.v1.PullResponse toProto(PullResponse response) {
        return io.reliefmesh.sync.grpc.v1.PullResponse.newBuilder()
                .addAllRecords(response.records().stream().map(SyncProtos::toProto).toList())
                .setCursor(toProto(response.cursor()))
                .setHasMore(response.hasMore())
                .build();
    }

    public static PullResponse fromProto(io.reliefmesh.sync.grpc.v1.PullResponse proto) {
        if (!proto.hasCursor()) {
            throw new IllegalArgumentException("a pull response must carry a cursor");
        }
        return new PullResponse(records(proto.getRecordsList()), fromProto(proto.getCursor()), proto.getHasMore());
    }

    private static List<ReliefRecord> records(List<io.reliefmesh.sync.grpc.v1.Record> protos) {
        return protos.stream().map(SyncProtos::fromProto).toList();
    }
}
