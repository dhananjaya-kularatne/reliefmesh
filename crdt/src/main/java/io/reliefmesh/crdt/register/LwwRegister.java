package io.reliefmesh.crdt.register;

import io.reliefmesh.crdt.Crdt;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import java.util.Objects;

/**
 * A last-writer-wins register: a single value, such as a shelter's status, where the write
 * with the latest timestamp wins.
 *
 * <p>Every write carries the {@link HlcTimestamp} it was made at. Merging keeps the write with
 * the larger timestamp. Timestamps from different replicas are never equal, so every replica
 * picks the same winner.
 *
 * <p>When two writes are made concurrently, the earlier-stamped one is discarded. That suits
 * values where only the current state matters, such as "full" or "has space". It does not suit
 * values where every write must be kept, such as a list of missing persons.
 *
 * <p>The register is its own delta: a write is sent as a register holding just that write.
 *
 * <p>Immutable: {@link #set} returns a new register.
 *
 * @param <V> the type of the value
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
     * Returns this register after a write of {@code value} at {@code timestamp}. If the
     * register already holds a later write, the new write loses and nothing changes.
     */
    public LwwRegister<V> set(V value, HlcTimestamp timestamp) {
        return merge(of(value, timestamp));
    }

    /**
     * Keeps the write with the later timestamp.
     *
     * @throws IllegalStateException if both registers have the same timestamp but different
     *     values. A timestamp identifies exactly one write, so this means a replica reused a
     *     timestamp, which is a bug. Picking either value would silently lose the other and
     *     could make replicas disagree.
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
