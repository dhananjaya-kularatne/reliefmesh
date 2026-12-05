package io.reliefmesh.model;

import static io.reliefmesh.model.FieldType.COUNT;
import static io.reliefmesh.model.FieldType.TEXT;

import java.util.Map;
import java.util.Objects;

/**
 * The kinds of record volunteers create, and the fields each kind has.
 *
 * <p>The list of fields is fixed per kind, so a misspelled field name is rejected instead of
 * silently creating a new field that nobody reads. All fields are optional: a volunteer with
 * little time may only know the location.
 */
public enum RecordKind {

    /** People who need to be rescued. */
    RESCUE_REQUEST(Map.of(
            "location", TEXT,
            "people", COUNT,
            "situation", TEXT,
            "status", TEXT)),

    /** A shelter and how full it is. */
    SHELTER_STATUS(Map.of(
            "name", TEXT,
            "location", TEXT,
            "capacity", COUNT,
            "occupancy", COUNT,
            "status", TEXT)),

    /** Supplies needed at a place. */
    SUPPLY_NEED(Map.of(
            "location", TEXT,
            "item", TEXT,
            "quantity", COUNT,
            "status", TEXT)),

    /** A person reported missing. */
    MISSING_PERSON(Map.of(
            "name", TEXT,
            "age", COUNT,
            "last_seen_location", TEXT,
            "contact", TEXT,
            "status", TEXT));

    private final Map<String, FieldType> fields;

    RecordKind(Map<String, FieldType> fields) {
        this.fields = fields;
    }

    /** Returns the fields of this kind and their types. */
    public Map<String, FieldType> fields() {
        return fields;
    }

    /**
     * Returns the type of {@code field}.
     *
     * @throws IllegalArgumentException if this kind has no such field
     */
    public FieldType typeOf(String field) {
        FieldType type = fields.get(Objects.requireNonNull(field, "field"));
        if (type == null) {
            throw new IllegalArgumentException(name() + " has no field \"" + field + "\"");
        }
        return type;
    }

    /**
     * Checks that {@code field} belongs to this kind and that {@code value} is allowed in it.
     *
     * @throws IllegalArgumentException if either is not the case
     */
    public void requireValid(String field, String value) {
        typeOf(field).require(value);
    }
}
