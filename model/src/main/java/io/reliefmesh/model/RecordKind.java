package io.reliefmesh.model;

import static io.reliefmesh.model.FieldType.COUNT;
import static io.reliefmesh.model.FieldType.TEXT;

import java.util.Map;
import java.util.Objects;

/** The kinds of record volunteers create, each with a fixed set of optional fields. */
public enum RecordKind {

    /** People who need to be rescued. */
    RESCUE_REQUEST(Priority.URGENT, Map.of(
            "location", TEXT,
            "people", COUNT,
            "situation", TEXT,
            "status", TEXT)),

    /** A shelter and how full it is. */
    SHELTER_STATUS(Priority.ROUTINE, Map.of(
            "name", TEXT,
            "location", TEXT,
            "capacity", COUNT,
            "occupancy", COUNT,
            "status", TEXT)),

    /** Supplies needed at a place. */
    SUPPLY_NEED(Priority.ROUTINE, Map.of(
            "location", TEXT,
            "item", TEXT,
            "quantity", COUNT,
            "status", TEXT)),

    /** A person reported missing. */
    MISSING_PERSON(Priority.URGENT, Map.of(
            "name", TEXT,
            "age", COUNT,
            "last_seen_location", TEXT,
            "contact", TEXT,
            "status", TEXT));

    private final Priority priority;
    private final Map<String, FieldType> fields;

    RecordKind(Priority priority, Map<String, FieldType> fields) {
        this.priority = priority;
        this.fields = fields;
    }

    /** Returns how soon records of this kind must travel. */
    public Priority priority() {
        return priority;
    }

    /** Returns the fields of this kind and their types. */
    public Map<String, FieldType> fields() {
        return fields;
    }

    /** Returns the type of {@code field}, or throws if this kind has no such field. */
    public FieldType typeOf(String field) {
        FieldType type = fields.get(Objects.requireNonNull(field, "field"));
        if (type == null) {
            throw new IllegalArgumentException(name() + " has no field \"" + field + "\"");
        }
        return type;
    }

    /** Throws if {@code field} does not belong to this kind or {@code value} does not fit it. */
    public void requireValid(String field, String value) {
        typeOf(field).require(value);
    }
}
