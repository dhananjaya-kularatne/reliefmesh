package io.reliefmesh.crdt.register;

import io.reliefmesh.crdt.Crdt;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import java.util.Objects;

/**
 * A last-writer-wins register: a single value where the write with the latest timestamp wins.
 * Immutable.
 */
public record LwwRegister<V>(V value, HlcTimestamp timestamp) implements Crdt<LwwRegister<V>> {

    public LwwRegister {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(timestamp, "timestamp");
    }

    /** Returns a register holding {@code value}, written at {@code timestamp}. */
    public static <V> LwwRegister<V> of(V value, HlcTimestamp timestamp) {
        return new LwwRegister<>(value, timestamp);
    }

    /**
     * Returns this register after a write of {@code value}, unless it already holds a later write.
     */
    public LwwRegister<V> set(V value, HlcTimestamp timestamp) {
        return merge(of(value, timestamp));
    }

    /**
     * Keeps the later write. Throws if both have the same timestamp but different values, since
     * that is a bug.
     */
    @Override
    public LwwRegister<V> merge(LwwRegister<V> other) {
        Objects.requireNonNull(other, "other");
        int order = timestamp.compareTo(other.timestamp);
        if (order > 0) {
            return this;
        }
        if (order < 0) {
            return other;
        }
        if (!value.equals(other.value)) {
            throw new IllegalStateException("two different values written at the same timestamp "
                    + timestamp + ": " + value + " and " + other.value);
        }
        return this;
    }
}
