package io.reliefmesh.raft;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The log and vote a node keeps across restarts. */
class InMemoryRaftStoreTest {

    private final InMemoryRaftStore store = new InMemoryRaftStore();

    @Test
    void anEmptyLogEndsAtZero() {
        assertThat(store.lastIndex()).isZero();
        assertThat(store.termAt(0)).isZero();
        assertThat(store.entries(1, 10)).isEmpty();
    }

    @Test
    void entriesAreReadBackInPagesAndCutFromAnIndex() {
        store.append(List.of(new Entry(1, 1, "a"), new Entry(2, 1, "b"), new Entry(3, 2, "c")));

        assertThat(store.entries(2, 1)).containsExactly(new Entry(2, 1, "b"));
        assertThat(store.termAt(3)).isEqualTo(2);
        store.truncateFrom(2);
        assertThat(store.entries(1, 10)).containsExactly(new Entry(1, 1, "a"));
    }

    @Test
    void entriesMustFollowTheLastOne() {
        store.append(List.of(new Entry(1, 1, "a")));

        assertThatIllegalArgumentException().isThrownBy(() -> store.append(List.of(new Entry(3, 1, "c"))));
        assertThatIllegalArgumentException().isThrownBy(() -> store.termAt(2));
    }

    @Test
    void theTermNeverGoesBack() {
        store.save(3, Optional.of("a"));

        assertThatIllegalArgumentException().isThrownBy(() -> store.save(2, Optional.empty()));
        assertThat(store.votedFor()).contains("a");
    }
}
