package io.reliefmesh.sync;

import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.ReliefRecord;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** The changed records, each whole and at most once, and the cursor to send next time. */
public record PullResponse(List<ReliefRecord> records, Cursor cursor, boolean hasMore) {

    public PullResponse {
        records = List.copyOf(Objects.requireNonNull(records, "records"));
        Objects.requireNonNull(cursor, "cursor");
        SyncLimits.requireBatchSize(records.size(), "a pull response");
        Set<RecordId> ids = new HashSet<>();
        for (ReliefRecord record : records) {
            if (!ids.add(record.id())) {
                throw new IllegalArgumentException("record " + record.id() + " appears twice");
            }
        }
        if (hasMore && records.isEmpty()) {
            throw new IllegalArgumentException("a response with more to come must carry records");
        }
    }
}
