package io.reliefmesh.sync;

import io.reliefmesh.crdt.ReplicaId;
import java.util.Objects;

/**
 * How far a device has read a hub's changes. Positions belong to one hub, so another hub's cursor
 * starts from 0.
 */
public record Cursor(ReplicaId hub, long position) {

    public Cursor {
        Objects.requireNonNull(hub, "hub");
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative: " + position);
        }
    }

    /** Returns a cursor at the start of {@code hub}'s sequence, before any change. */
    public static Cursor start(ReplicaId hub) {
        return new Cursor(hub, 0);
    }

    /** Returns this position if the cursor belongs to {@code hub}, otherwise 0. */
    public long positionFor(ReplicaId hub) {
        return this.hub.equals(Objects.requireNonNull(hub, "hub")) ? position : 0;
    }

    @Override
    public String toString() {
        return hub + "@" + position;
    }
}
