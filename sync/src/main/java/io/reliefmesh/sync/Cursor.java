package io.reliefmesh.sync;

import io.reliefmesh.crdt.ReplicaId;
import java.util.Objects;

/**
 * How far a device has read a hub's changes: "I have everything from hub {@code hub} up to
 * position {@code position}".
 *
 * <p>Every time a hub stores a change to a record, it gives that record the next position in
 * its own sequence: 1, 2, 3 and so on. A device keeps the cursor from its last pull and sends
 * it with the next one, and the hub returns only the records with a higher position. The
 * cursor works like a bookmark, so a device never downloads everything again after a short
 * disconnection.
 *
 * <p>Positions only mean something to the hub that assigned them, so the cursor names its hub.
 * A device that brings a cursor from a different hub starts again from the beginning. That
 * costs a full download but is always correct, because receiving a record it already has
 * changes nothing.
 *
 * @param hub      the hub whose sequence the position belongs to
 * @param position the highest position the device has received, 0 if none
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

    /**
     * Returns where reading {@code hub}'s sequence should continue from: this cursor's position
     * if it belongs to {@code hub}, otherwise 0.
     */
    public long positionFor(ReplicaId hub) {
        return this.hub.equals(Objects.requireNonNull(hub, "hub")) ? position : 0;
    }

    @Override
    public String toString() {
        return hub + "@" + position;
    }
}
