package io.reliefmesh.sync;

import io.reliefmesh.crdt.ReplicaId;
import java.util.Objects;
import java.util.Optional;

/**
 * A device asking a hub for the records that changed since its last pull.
 *
 * <p>A device that has never pulled sends no cursor and receives everything. Pulling is only
 * reading, so asking again with the same cursor is always safe.
 *
 * @param after where the device's last pull ended, or empty if it has never pulled
 * @param limit the most records to return, from 1 to {@link SyncLimits#MAX_RECORDS_PER_MESSAGE}
 */
public record PullRequest(Optional<Cursor> after, int limit) {

    public PullRequest {
        Objects.requireNonNull(after, "after");
        if (limit < 1 || limit > SyncLimits.MAX_RECORDS_PER_MESSAGE) {
            throw new IllegalArgumentException(
                    "limit must be from 1 to " + SyncLimits.MAX_RECORDS_PER_MESSAGE + ": " + limit);
        }
    }

    /** Returns a request for everything, for a device that has never pulled. */
    public static PullRequest first(int limit) {
        return new PullRequest(Optional.empty(), limit);
    }

    /** Returns a request for what changed after {@code cursor}. */
    public static PullRequest after(Cursor cursor, int limit) {
        return new PullRequest(Optional.of(Objects.requireNonNull(cursor, "cursor")), limit);
    }

    /** Returns the position in {@code hub}'s sequence to continue from. */
    public long positionFor(ReplicaId hub) {
        return after.map(cursor -> cursor.positionFor(hub)).orElse(0L);
    }
}
