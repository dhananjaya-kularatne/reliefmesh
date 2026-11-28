package io.reliefmesh.crdt.clock;

import io.reliefmesh.crdt.ReplicaId;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Records how many changes from each replica have been seen, for example
 * {@code {hub-colombo: 3, hub-gampaha: 5}}.
 *
 * <p>Comparing two version vectors tells whether one replica has seen everything the other
 * has, or whether each has seen changes the other is missing. Sync uses this to work out what
 * to send.
 *
 * <p>A version vector is immutable: {@link #increment} and {@link #merge} return a new one.
 * Replicas with a count of zero are not stored, so {@code {a: 0}} and {@code {}} are equal.
 */
public record VersionVector(SortedMap<ReplicaId, Long> counters) {

    private static final VersionVector EMPTY = new VersionVector(new TreeMap<>());

    public VersionVector {
        Objects.requireNonNull(counters, "counters");
        TreeMap<ReplicaId, Long> copy = new TreeMap<>();
        counters.forEach((replica, count) -> {
            Objects.requireNonNull(replica, "replica");
            Objects.requireNonNull(count, "count");
            if (count < 0) {
                throw new IllegalArgumentException("count for " + replica + " must not be negative: " + count);
            }
            if (count > 0) {
                copy.put(replica, count);
            }
        });
        counters = Collections.unmodifiableSortedMap(copy);
    }

    /** Returns a version vector that has seen nothing. */
    public static VersionVector empty() {
        return EMPTY;
    }

    /** Returns a version vector with the given counts. */
    public static VersionVector of(Map<ReplicaId, Long> counters) {
        return new VersionVector(new TreeMap<>(counters));
    }

    /** Returns how many changes from {@code replica} have been seen, or 0 if none. */
    public long get(ReplicaId replica) {
        return counters.getOrDefault(Objects.requireNonNull(replica, "replica"), 0L);
    }

    /** Returns a copy with the count for {@code replica} increased by one. */
    public VersionVector increment(ReplicaId replica) {
        TreeMap<ReplicaId, Long> next = new TreeMap<>(counters);
        next.put(replica, Math.addExact(get(replica), 1L));
        return new VersionVector(next);
    }

    /** Returns a version vector that has seen everything this one or {@code other} has seen. */
    public VersionVector merge(VersionVector other) {
        Objects.requireNonNull(other, "other");
        TreeMap<ReplicaId, Long> merged = new TreeMap<>(counters);
        other.counters.forEach((replica, count) -> merged.merge(replica, count, Long::max));
        return new VersionVector(merged);
    }

    /** Compares what this version vector has seen with what {@code other} has seen. */
    public Causality compare(VersionVector other) {
        Objects.requireNonNull(other, "other");
        TreeSet<ReplicaId> replicas = new TreeSet<>(counters.keySet());
        replicas.addAll(other.counters.keySet());

        boolean thisHasMore = false;
        boolean otherHasMore = false;
        for (ReplicaId replica : replicas) {
            long mine = get(replica);
            long theirs = other.get(replica);
            if (mine > theirs) {
                thisHasMore = true;
            } else if (theirs > mine) {
                otherHasMore = true;
            }
        }

        if (thisHasMore && otherHasMore) {
            return Causality.CONCURRENT;
        } else if (thisHasMore) {
            return Causality.AFTER;
        } else if (otherHasMore) {
            return Causality.BEFORE;
        } else {
            return Causality.EQUAL;
        }
    }

    /** Returns true if this version vector has seen everything {@code other} has seen. */
    public boolean includes(VersionVector other) {
        Causality causality = compare(other);
        return causality == Causality.EQUAL || causality == Causality.AFTER;
    }

    @Override
    public String toString() {
        return counters.toString();
    }
}
