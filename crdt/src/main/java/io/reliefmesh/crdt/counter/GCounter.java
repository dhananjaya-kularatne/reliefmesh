package io.reliefmesh.crdt.counter;

import io.reliefmesh.crdt.Crdt;
import io.reliefmesh.crdt.ReplicaId;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * A grow-only counter: a number that can only go up, such as the number of people rescued.
 *
 * <p>Each replica keeps its own running count, and the value is the sum of all of them, for
 * example {@code {phone-kamal=5, phone-nimali=3}} has the value 8. Merging keeps the larger
 * count for each replica. A count only ever grows, so the larger one already includes the
 * smaller one, and receiving the same change twice cannot count it twice.
 *
 * <p>A replica must only increment its own count. Two replicas incrementing the same entry
 * independently would both write "my count is now N", and one of the increments would be lost.
 *
 * <p>Immutable: changes return a new counter. Replicas with a count of zero are not stored.
 */
public record GCounter(SortedMap<ReplicaId, Long> counts) implements Crdt<GCounter> {

    private static final GCounter EMPTY = new GCounter(new TreeMap<>());

    public GCounter {
        Objects.requireNonNull(counts, "counts");
        TreeMap<ReplicaId, Long> copy = new TreeMap<>();
        counts.forEach((replica, count) -> {
            Objects.requireNonNull(replica, "replica");
            Objects.requireNonNull(count, "count");
            if (count < 0) {
                throw new IllegalArgumentException("count for " + replica + " must not be negative: " + count);
            }
            if (count > 0) {
                copy.put(replica, count);
            }
        });
        counts = Collections.unmodifiableSortedMap(copy);
    }

    /** Returns a counter with the value zero. */
    public static GCounter empty() {
        return EMPTY;
    }

    /** Returns a counter with the given per-replica counts. */
    public static GCounter of(Map<ReplicaId, Long> counts) {
        return new GCounter(new TreeMap<>(counts));
    }

    /** Returns the total: the sum of every replica's count. */
    public long value() {
        long total = 0;
        for (long count : counts.values()) {
            total = Math.addExact(total, count);
        }
        return total;
    }

    /** Returns the count contributed by {@code replica}, or 0 if none. */
    public long get(ReplicaId replica) {
        return counts.getOrDefault(Objects.requireNonNull(replica, "replica"), 0L);
    }

    /**
     * Returns only the change that adding {@code amount} for {@code replica} makes: a counter
     * holding that replica's new count and nothing else. This is what gets sent to other
     * replicas. Merge it into this counter to apply it locally.
     *
     * @throws IllegalArgumentException if {@code amount} is not positive
     */
    public GCounter incrementDelta(ReplicaId replica, long amount) {
        Objects.requireNonNull(replica, "replica");
        if (amount < 1) {
            throw new IllegalArgumentException("amount must be positive: " + amount);
        }
        TreeMap<ReplicaId, Long> delta = new TreeMap<>();
        delta.put(replica, Math.addExact(get(replica), amount));
        return new GCounter(delta);
    }

    /** Returns this counter with {@code amount} added for {@code replica}. */
    public GCounter increment(ReplicaId replica, long amount) {
        return merge(incrementDelta(replica, amount));
    }

    @Override
    public GCounter merge(GCounter other) {
        Objects.requireNonNull(other, "other");
        TreeMap<ReplicaId, Long> merged = new TreeMap<>(counts);
        other.counts.forEach((replica, count) -> merged.merge(replica, count, Long::max));
        return new GCounter(merged);
    }

    @Override
    public String toString() {
        return "GCounter" + counts;
    }
}
