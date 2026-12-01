package io.reliefmesh.crdt.clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import org.junit.jupiter.api.Test;

class DotTest {

    private static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    private static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");

    @Test
    void equalWhenReplicaAndCounterAreEqual() {
        assertThat(new Dot(KAMAL, 3)).isEqualTo(new Dot(KAMAL, 3));
        assertThat(new Dot(KAMAL, 3)).isNotEqualTo(new Dot(NIMALI, 3));
        assertThat(new Dot(KAMAL, 3)).isNotEqualTo(new Dot(KAMAL, 4));
    }

    @Test
    void ordersByReplicaThenCounter() {
        assertThat(new Dot(KAMAL, 9)).isLessThan(new Dot(NIMALI, 1));
        assertThat(new Dot(KAMAL, 1)).isLessThan(new Dot(KAMAL, 2));
    }

    @Test
    void printsAsReplicaAndCounter() {
        assertThat(new Dot(KAMAL, 3)).hasToString("phone-kamal:3");
    }

    @Test
    void countersStartAtOne() {
        assertThatThrownBy(() -> new Dot(KAMAL, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAMissingReplica() {
        assertThatThrownBy(() -> new Dot(null, 1)).isInstanceOf(NullPointerException.class);
    }
}
