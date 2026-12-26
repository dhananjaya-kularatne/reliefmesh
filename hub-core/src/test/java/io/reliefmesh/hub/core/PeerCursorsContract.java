package io.reliefmesh.hub.core;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.sync.Cursor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Tests every {@link PeerCursors} must pass. */
public abstract class PeerCursorsContract {

    private static final ReplicaId GAMPAHA = ReplicaId.of("hub-gampaha");
    private static final ReplicaId KANDY = ReplicaId.of("hub-kandy");

    protected PeerCursors cursors;

    protected abstract PeerCursors newCursors();

    @BeforeEach
    public void createCursors() {
        cursors = newCursors();
    }

    @Test
    public void aPeerNeverPulledFromHasNoCursor() {
        assertThat(cursors.get(GAMPAHA)).isEmpty();
    }

    @Test
    public void keepsTheLatestCursorForEachPeer() {
        cursors.put(new Cursor(GAMPAHA, 10));
        cursors.put(new Cursor(KANDY, 3));
        cursors.put(new Cursor(GAMPAHA, 25));

        assertThat(cursors.get(GAMPAHA)).contains(new Cursor(GAMPAHA, 25));
        assertThat(cursors.get(KANDY)).contains(new Cursor(KANDY, 3));
    }
}
