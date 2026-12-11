package io.reliefmesh.sync;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Small rescue requests for message tests. */
final class Records {

    private static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");

    private Records() {
    }

    /** Returns a rescue request whose ID is fixed by {@code seed}. */
    static ReliefRecord rescue(long seed) {
        RecordId id = RecordId.generate(() -> 1_764_547_200_000L, new Random(seed));
        return ReliefRecord.create(id, RecordKind.RESCUE_REQUEST,
                Map.of("location", "Kaduwela", "people", "4"), new HlcTimestamp(1_000, 0, KAMAL));
    }

    /** Returns {@code count} different rescue requests. */
    static List<ReliefRecord> rescues(int count) {
        List<ReliefRecord> records = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            records.add(rescue(i));
        }
        return records;
    }
}
