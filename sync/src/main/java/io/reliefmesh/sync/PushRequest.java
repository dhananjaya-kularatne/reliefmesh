package io.reliefmesh.sync;

import io.reliefmesh.model.ReliefRecord;
import java.util.List;
import java.util.Objects;

/**
 * A device sending the changes it made, usually while offline, to a hub.
 *
 * <p>Each change is a record delta: only the fields that changed. The hub merges every delta
 * into its copy of the record. Sending the same request twice is safe, because merging a delta
 * that was already merged changes nothing. So a device that loses the connection before the
 * hub answers simply sends the request again.
 *
 * @param changes the record deltas, from 1 to {@link SyncLimits#MAX_RECORDS_PER_MESSAGE}
 */
public record PushRequest(List<ReliefRecord> changes) {

    public PushRequest {
        changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
        if (changes.isEmpty()) {
            throw new IllegalArgumentException("a push must carry at least one change");
        }
        SyncLimits.requireBatchSize(changes.size(), "a push");
    }
}
