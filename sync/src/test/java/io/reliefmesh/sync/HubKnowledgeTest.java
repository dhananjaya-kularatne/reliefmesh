package io.reliefmesh.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.VersionVector;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HubKnowledgeTest {

    private static final ReplicaId COLOMBO = ReplicaId.of("hub-colombo");
    private static final ReplicaId GAMPAHA = ReplicaId.of("hub-gampaha");

    @Test
    void tellsHowFarAHubHoldsAnother() {
        HubKnowledge knowledge = new HubKnowledge(COLOMBO,
                Map.of(GAMPAHA, VersionVector.of(Map.of(COLOMBO, 12L, GAMPAHA, 30L))));

        assertThat(knowledge.position(GAMPAHA, COLOMBO)).isEqualTo(12);
        assertThat(knowledge.position(GAMPAHA, ReplicaId.of("hub-kandy"))).isZero();
        assertThat(knowledge.position(COLOMBO, GAMPAHA)).isZero();
    }

    @Test
    void keepsItsOwnCopy() {
        Map<ReplicaId, VersionVector> holds = new HashMap<>(Map.of(GAMPAHA, VersionVector.empty()));
        HubKnowledge knowledge = new HubKnowledge(COLOMBO, holds);

        holds.put(COLOMBO, VersionVector.of(Map.of(COLOMBO, 1L)));

        assertThat(knowledge.holds()).containsOnlyKeys(GAMPAHA);
    }

    @Test
    void rejectsMissingParts() {
        assertThatNullPointerException().isThrownBy(() -> new HubKnowledge(null, Map.of()));
        assertThatNullPointerException().isThrownBy(() -> new HubKnowledge(COLOMBO, null));
    }
}
