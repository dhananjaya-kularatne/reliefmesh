package io.reliefmesh.crdt.clock;

import io.reliefmesh.crdt.ReplicaId;
import java.util.Comparator;
import java.util.Objects;

/**
 * A hybrid logical clock timestamp, ordered by wall time, then logical counter, then replica. Two
 * replicas never issue equal timestamps.
 */
public record HlcTimestamp(long wallTime, int logical, ReplicaId replica)
        implements Comparable<HlcTimestamp> {

    private static final Comparator<HlcTimestamp> ORDER =
            Comparator.comparingLong(HlcTimestamp::wallTime)
                    .thenComparingInt(HlcTimestamp::logical)
                    .thenComparing(HlcTimestamp::replica);

    public HlcTimestamp {
        Objects.requireNonNull(replica, "replica");
        if (wallTime < 0) {
            throw new IllegalArgumentException("wallTime must not be negative: " + wallTime);
        }
        if (logical < 0) {
            throw new IllegalArgumentException("logical must not be negative: " + logical);
        }
    }

    @Override
    public int compareTo(HlcTimestamp other) {
        return ORDER.compare(this, other);
    }

    public boolean isAfter(HlcTimestamp other) {
        return compareTo(other) > 0;
    }

    public boolean isBefore(HlcTimestamp other) {
        return compareTo(other) < 0;
    }
}
