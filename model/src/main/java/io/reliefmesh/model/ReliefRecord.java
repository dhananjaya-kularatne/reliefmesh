package io.reliefmesh.model;

import io.reliefmesh.crdt.Crdt;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.map.LwwMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A relief record that any device or hub can change offline. Fields merge one by one, and the
 * latest write to a field wins.
 */
public record ReliefRecord(RecordId id, RecordKind kind, LwwMap<String, String> fields)
        implements Crdt<ReliefRecord> {

    public ReliefRecord {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(fields, "fields");
        fields.fields().forEach((field, register) -> {
            FieldType type = kind.typeOf(field);
            register.value().ifPresent(type::require);
        });
    }

    /** Returns a record with no fields set. */
    public static ReliefRecord empty(RecordId id, RecordKind kind) {
        return new ReliefRecord(id, kind, LwwMap.empty());
    }

    /** Returns a new record with {@code values} set; also the delta sent when it is created. */
    public static ReliefRecord create(
            RecordId id, RecordKind kind, Map<String, String> values, HlcTimestamp timestamp) {
        ReliefRecord record = empty(id, kind);
        for (Map.Entry<String, String> value : values.entrySet()) {
            record = record.set(value.getKey(), value.getValue(), timestamp);
        }
        return record;
    }

    /** Returns the value of {@code field}, or empty if it was never set or was cleared. */
    public Optional<String> get(String field) {
        kind.typeOf(field);
        return fields.get(field);
    }

    /** Returns the fields that have a value, without cleared ones. */
    public Map<String, String> values() {
        return fields.asMap();
    }

    /** Returns only the change that setting {@code field} to {@code value} makes. */
    public ReliefRecord setDelta(String field, String value, HlcTimestamp timestamp) {
        kind.requireValid(field, value);
        return new ReliefRecord(id, kind, fields.putDelta(field, value, timestamp));
    }

    /** Returns only the change that clearing {@code field} makes. */
    public ReliefRecord clearDelta(String field, HlcTimestamp timestamp) {
        kind.typeOf(field);
        return new ReliefRecord(id, kind, fields.removeDelta(field, timestamp));
    }

    /** Returns this record with {@code field} set to {@code value}, unless a later write exists. */
    public ReliefRecord set(String field, String value, HlcTimestamp timestamp) {
        return merge(setDelta(field, value, timestamp));
    }

    /** Returns this record with {@code field} cleared, unless a later write exists. */
    public ReliefRecord clear(String field, HlcTimestamp timestamp) {
        return merge(clearDelta(field, timestamp));
    }

    /** Merges two copies of the same record field by field. Throws if the ID or kind differs. */
    @Override
    public ReliefRecord merge(ReliefRecord other) {
        Objects.requireNonNull(other, "other");
        if (!id.equals(other.id)) {
            throw new IllegalArgumentException("cannot merge different records: " + id + " and " + other.id);
        }
        if (kind != other.kind) {
            throw new IllegalArgumentException(
                    "record " + id + " is a " + kind + " here and a " + other.kind + " in the other copy");
        }
        return new ReliefRecord(id, kind, fields.merge(other.fields));
    }
}
