package io.reliefmesh.hub;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.PeerCursors;
import io.reliefmesh.sync.Cursor;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** {@link PeerCursors} in PostgreSQL. Not thread-safe; the hub thread uses it. */
public final class PostgresPeerCursors implements PeerCursors {

    private final JdbcClient jdbc;

    public PostgresPeerCursors(JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    @Override
    public Optional<Cursor> get(ReplicaId peer) {
        return jdbc.sql("SELECT position FROM peer_cursors WHERE peer = :peer")
                .param("peer", Objects.requireNonNull(peer, "peer").value())
                .query(Long.class)
                .optional()
                .map(position -> new Cursor(peer, position));
    }

    @Override
    public void put(Cursor cursor) {
        jdbc.sql("""
                        INSERT INTO peer_cursors (peer, position) VALUES (:peer, :position)
                        ON CONFLICT (peer) DO UPDATE SET position = excluded.position""")
                .param("peer", cursor.hub().value())
                .param("position", cursor.position())
                .update();
    }
}
