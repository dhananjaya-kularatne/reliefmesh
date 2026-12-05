package io.reliefmesh.model;

import io.reliefmesh.crdt.Crdt;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.map.LwwMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A relief record, such as a rescue request or a shelter's status, that any device or hub can
 * change while offline and that merges with every other copy of itself.
 *
 * <p>The ID and the kind are fixed when the record is created. The fields are a
 * {@link LwwMap}: changes to different fields are all kept, and of two changes to the same
 * field the one with the later timestamp wins. If one volunteer updates the number of people
 * while another updates the situation, both updates survive the merge.
 *
 * <p>Every field name must belong to the record's kind and every value must fit the field's
 * type. This is checked on every record created, including records received from other
 * replicas, so an invalid record cannot exist.
 *
 * <p>Like the CRDTs it is built on, a record has delta mutators: {@link #setDelta} returns only
 * the change, which is what a device stores in its outbox and sends. {@link #set} applies the
 * change to this record.
 *
 * @param id     the record's ID
 * @param kind   what kind of record it is
 * @param fields the record's fields, including removed ones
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

    /**
     * Returns a new record with {@code values} set, all at {@code timestamp}. This is also the
     * delta a device sends when it creates the record.
     */
    public static ReliefRecord create(
            RecordId id, RecordKind kind, Map<String, String> values, HlcTimestamp timestamp) {
        ReliefRecord record = empty(id, kind);
        for (Map.Entry<String, String> value : values.entrySet()) {
            record = record.set(value.getKey(), value.getValue(), timestamp);
        }
        return record;
    }

    /**
     * Returns the value of {@code field}, or empty if it was never set or was cleared.
     *
     * @throws IllegalArgumentException if this kind of record has no such field
     */
    public Optional<String> get(String field) {
        kind.typeOf(field);
        return fields.get(field);
    }

    /** Returns the fields that have a value, without cleared ones. */
    public Map<String, String> values() {
        return fields.asMap();
    }

    /**
     * Returns only the change that setting {@code field} to {@code value} at {@code timestamp}
     * makes.
     *
     * @throws IllegalArgumentException if the field does not belong to this kind of record, or
     *                                  the value does not fit the field
     */
    public ReliefRecord setDelta(String field, String value, HlcTimestamp timestamp) {
        kind.requireValid(field, value);
        return new ReliefRecord(id, kind, fields.putDelta(field, value, timestamp));
    }

    /**
     * Returns only the change that clearing {@code field} at {@code timestamp} makes.
     *
     * @throws IllegalArgumentException if the field does not belong to this kind of record
     */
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

    /**
     * Merges two copies of the same record field by field.
     *
     * @throws IllegalArgumentException if {@code other} is a different record, or claims a
     *                                  different kind for the same ID
     */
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
