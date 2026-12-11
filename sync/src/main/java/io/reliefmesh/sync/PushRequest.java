package io.reliefmesh.sync;

import io.reliefmesh.model.ReliefRecord;
import java.util.List;
import java.util.Objects;

/** Record deltas a device sends to a hub. Sending the same request twice is safe. */
public record PushRequest(List<ReliefRecord> changes) {

    public PushRequest {
        changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
        if (changes.isEmpty()) {
            throw new IllegalArgumentException("a push must carry at least one change");
        }
        SyncLimits.requireBatchSize(changes.size(), "a push");
    }
}
