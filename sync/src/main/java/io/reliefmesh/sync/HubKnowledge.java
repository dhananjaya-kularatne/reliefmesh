package io.reliefmesh.sync;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.VersionVector;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * What {@code hub} knows about the region: {@code holds.get(h).get(o)} is the position up to which
 * hub h holds hub o's records. Hubs exchange it so each learns when every hub holds a change.
 */
public record HubKnowledge(ReplicaId hub, Map<ReplicaId, VersionVector> holds) {

    public HubKnowledge {
        Objects.requireNonNull(hub, "hub");
        Objects.requireNonNull(holds, "holds");
        holds.forEach((holder, positions) -> {
            Objects.requireNonNull(holder, "holder");
            Objects.requireNonNull(positions, "positions");
        });
        holds = Collections.unmodifiableMap(new TreeMap<>(holds));
    }

    /** Returns how far {@code holder} holds {@code origin}'s records, as far as this hub knows. */
    public long position(ReplicaId holder, ReplicaId origin) {
        VersionVector positions = holds.get(Objects.requireNonNull(holder, "holder"));
        return positions == null ? 0 : positions.get(origin);
    }
}
