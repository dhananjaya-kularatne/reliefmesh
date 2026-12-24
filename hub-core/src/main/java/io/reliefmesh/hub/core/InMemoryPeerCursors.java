package io.reliefmesh.hub.core;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.sync.Cursor;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** {@link PeerCursors} in memory, for tests and the simulation. Not thread-safe. */
public final class InMemoryPeerCursors implements PeerCursors {

    private final Map<ReplicaId, Cursor> cursors = new HashMap<>();

    @Override
    public Optional<Cursor> get(ReplicaId peer) {
        return Optional.ofNullable(cursors.get(Objects.requireNonNull(peer, "peer")));
    }

    @Override
    public void put(Cursor cursor) {
        cursors.put(cursor.hub(), cursor);
    }
}
