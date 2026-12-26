package io.reliefmesh.hub.core;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.sync.Cursor;
import java.util.Optional;

/** How far a hub has pulled from each neighbour hub. Not thread-safe. */
public interface PeerCursors {

    /** Returns the cursor to continue from with {@code peer}, or empty if never pulled from it. */
    Optional<Cursor> get(ReplicaId peer);

    /** Saves {@code cursor} as the place to continue from with the hub it names. */
    void put(Cursor cursor);
}
