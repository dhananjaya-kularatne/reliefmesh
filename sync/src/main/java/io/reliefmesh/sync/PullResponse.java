package io.reliefmesh.sync;

import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.ReliefRecord;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A hub answering a {@link PullRequest} with the records that changed.
 *
 * <p>Each record is sent whole, as the hub currently has it, and at most once per response.
 * The device merges each one into its own copy, so a record it already has changes nothing.
 * It then keeps {@code cursor} for its next pull, and pulls again straight away while
 * {@code hasMore} is true.
 *
 * @param records the changed records, each at most once
 * @param cursor  where this response ends; the device sends it with its next pull
 * @param hasMore whether the hub has more changes after {@code cursor}
 */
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
