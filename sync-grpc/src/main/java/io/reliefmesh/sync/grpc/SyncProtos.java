package io.reliefmesh.sync.grpc;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.map.LwwMap;
import io.reliefmesh.crdt.register.LwwRegister;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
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
import java.util.TreeMap;

/**
 * Converts the sync messages between their Java types and their Protobuf form on the
 * network.
 *
 * <p>Converting from Protobuf builds the Java types through their constructors, so a message
 * from the network gets exactly the same checks as one created locally. Anything that does not
 * describe a valid message, such as an unknown record kind, a malformed ID, a field without a
 * timestamp or a field named twice, throws {@link IllegalArgumentException}.
 */
public final class SyncProtos {

    private SyncProtos() {
    }

    // Records

    public static io.reliefmesh.sync.grpc.v1.Record toProto(ReliefRecord record) {
        io.reliefmesh.sync.grpc.v1.Record.Builder proto = io.reliefmesh.sync.grpc.v1.Record.newBuilder()
                .setId(record.id().toString())
                .setKind(io.reliefmesh.sync.grpc.v1.RecordKind.valueOf(record.kind().name()));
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
        RecordKind kind = switch (proto.getKind()) {
            case RESCUE_REQUEST -> RecordKind.RESCUE_REQUEST;
            case SHELTER_STATUS -> RecordKind.SHELTER_STATUS;
            case SUPPLY_NEED -> RecordKind.SUPPLY_NEED;
            case MISSING_PERSON -> RecordKind.MISSING_PERSON;
            case RECORD_KIND_UNSPECIFIED, UNRECOGNIZED ->
                    throw new IllegalArgumentException("record " + id + " has no known kind");
        };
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
        return proto.build();
    }

    public static PullRequest fromProto(io.reliefmesh.sync.grpc.v1.PullRequest proto) {
        Optional<Cursor> after = proto.hasAfter() ? Optional.of(fromProto(proto.getAfter())) : Optional.empty();
        return new PullRequest(after, proto.getLimit());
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
