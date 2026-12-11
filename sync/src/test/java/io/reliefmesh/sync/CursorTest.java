package io.reliefmesh.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import org.junit.jupiter.api.Test;

class CursorTest {

    private static final ReplicaId COLOMBO = ReplicaId.of("hub-colombo");
    private static final ReplicaId GAMPAHA = ReplicaId.of("hub-gampaha");

    @Test
    void startsBeforeAnyChange() {
        assertThat(Cursor.start(COLOMBO)).isEqualTo(new Cursor(COLOMBO, 0));
    }

    @Test
    void continuesFromItsPositionOnItsOwnHub() {
        Cursor cursor = new Cursor(COLOMBO, 17);

        assertThat(cursor.positionFor(COLOMBO)).isEqualTo(17);
    }

    @Test
    void startsAgainOnAnotherHub() {
        Cursor cursor = new Cursor(COLOMBO, 17);

        assertThat(cursor.positionFor(GAMPAHA)).isZero();
    }

    @Test
    void readsAsHubAndPosition() {
        assertThat(new Cursor(COLOMBO, 17)).hasToString("hub-colombo@17");
    }

    @Test
    void rejectsANegativePosition() {
        assertThatThrownBy(() -> new Cursor(COLOMBO, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negative");
    }

    @Test
    void rejectsAMissingHub() {
        assertThatThrownBy(() -> new Cursor(null, 0)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Cursor.start(COLOMBO).positionFor(null))
                .isInstanceOf(NullPointerException.class);
    }
}
