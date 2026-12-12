package io.reliefmesh.hub.core;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.util.Map;
import java.util.Random;

/** Records for hub tests. */
public final class TestRecords {

    public static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    public static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");

    private TestRecords() {
    }

    /** Returns an ID that is fixed by {@code seed}. */
    public static RecordId id(long seed) {
        return RecordId.generate(() -> 1_764_547_200_000L, new Random(seed));
    }

    /** Returns a timestamp of {@code replica} at {@code wallTime}. */
    public static HlcTimestamp at(long wallTime, ReplicaId replica) {
        return new HlcTimestamp(wallTime, 0, replica);
    }

    /** Returns a supply need created by Kamal, with the ID fixed by {@code seed}. */
    public static ReliefRecord supply(long seed) {
        return ReliefRecord.create(id(seed), RecordKind.SUPPLY_NEED,
                Map.of("location", "Kaduwela", "item", "water"), at(1_000, KAMAL));
    }

    /** Returns a rescue request created by Kamal, with the ID fixed by {@code seed}. */
    public static ReliefRecord rescue(long seed) {
        return ReliefRecord.create(id(seed), RecordKind.RESCUE_REQUEST,
                Map.of("location", "Kaduwela", "people", "4"), at(1_000, KAMAL));
    }
}
