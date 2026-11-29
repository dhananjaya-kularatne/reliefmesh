package io.reliefmesh.crdt.counter;

import io.reliefmesh.crdt.Crdt;
import io.reliefmesh.crdt.ReplicaId;
import java.util.Objects;

/**
 * A counter that can go up and down, such as the number of people currently in a shelter.
 *
 * <p>It is two grow-only counters: one adds up every increase, the other every decrease, and
 * the value is the difference. Both only ever grow, so merging them keeps all the safety of
 * {@link GCounter}: changes can arrive in any order, and a repeated change is not counted twice.
 *
 * <p>The value can go below zero, for example when departures recorded at one hub reach
 * another hub before the matching arrivals. Nothing here enforces a minimum. Keeping a number
 * within limits across disconnected replicas needs coordination, which is the job of the
 * allocation service, not of a CRDT.
 *
 * <p>Immutable: changes return a new counter.
 */
public record PNCounter(GCounter increments, GCounter decrements) implements Crdt<PNCounter> {

    private static final PNCounter EMPTY = new PNCounter(GCounter.empty(), GCounter.empty());

    public PNCounter {
        Objects.requireNonNull(increments, "increments");
        Objects.requireNonNull(decrements, "decrements");
    }

    /** Returns a counter with the value zero. */
    public static PNCounter empty() {
        return EMPTY;
    }

    /** Returns the current value: all increases minus all decreases. */
    public long value() {
        return Math.subtractExact(increments.value(), decrements.value());
    }

    /**
     * Returns only the change that adding {@code amount} for {@code replica} makes. This is
     * what gets sent to other replicas.
     *
     * @throws IllegalArgumentException if {@code amount} is not positive
     */
    public PNCounter incrementDelta(ReplicaId replica, long amount) {
        return new PNCounter(increments.incrementDelta(replica, amount), GCounter.empty());
    }

    /**
     * Returns only the change that subtracting {@code amount} for {@code replica} makes. This
     * is what gets sent to other replicas.
     *
     * @throws IllegalArgumentException if {@code amount} is not positive
     */
    public PNCounter decrementDelta(ReplicaId replica, long amount) {
        return new PNCounter(GCounter.empty(), decrements.incrementDelta(replica, amount));
    }

    /** Returns this counter with {@code amount} added for {@code replica}. */
    public PNCounter increment(ReplicaId replica, long amount) {
        return merge(incrementDelta(replica, amount));
    }

    /** Returns this counter with {@code amount} subtracted for {@code replica}. */
    public PNCounter decrement(ReplicaId replica, long amount) {
        return merge(decrementDelta(replica, amount));
    }

    @Override
    public PNCounter merge(PNCounter other) {
        Objects.requireNonNull(other, "other");
        return new PNCounter(increments.merge(other.increments), decrements.merge(other.decrements));
    }

    @Override
    public String toString() {
        return "PNCounter[+" + increments.counts() + " -" + decrements.counts() + "]";
    }
}
