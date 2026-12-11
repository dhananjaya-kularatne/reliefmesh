package io.reliefmesh.crdt.clock;

import io.reliefmesh.crdt.ReplicaId;
import java.util.Comparator;
import java.util.Objects;

/**
 * A unique tag for one event: the replica and its event number, for example {@code phone-kamal:3}.
 */
public record Dot(ReplicaId replica, long counter) implements Comparable<Dot> {

    private static final Comparator<Dot> ORDER =
            Comparator.comparing(Dot::replica).thenComparingLong(Dot::counter);

    public Dot {
        Objects.requireNonNull(replica, "replica");
        if (counter < 1) {
            throw new IllegalArgumentException("counter must be at least 1: " + counter);
        }
    }

    @Override
    public int compareTo(Dot other) {
        return ORDER.compare(this, other);
    }

    @Override
    public String toString() {
        return replica + ":" + counter;
    }
}
