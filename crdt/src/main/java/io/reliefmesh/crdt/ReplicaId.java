package io.reliefmesh.crdt;

import java.util.Objects;

/** Identifies a hub or device. Used to break ties so every replica picks the same winner. */
public record ReplicaId(String value) implements Comparable<ReplicaId> {

    public ReplicaId {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new IllegalArgumentException("replica id must not be blank");
        }
    }

    public static ReplicaId of(String value) {
        return new ReplicaId(value);
    }

    @Override
    public int compareTo(ReplicaId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
