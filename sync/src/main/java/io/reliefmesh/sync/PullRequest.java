package io.reliefmesh.sync;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.model.RecordKind;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A device asking for the records that changed after its cursor, or for everything if it has none.
 * {@code kinds} limits it to some kinds of record, so urgent ones can be fetched first.
 */
public record PullRequest(Optional<Cursor> after, int limit, Set<RecordKind> kinds) {

    private static final Set<RecordKind> ALL_KINDS = Set.of(RecordKind.values());

    public PullRequest {
        Objects.requireNonNull(after, "after");
        kinds = Set.copyOf(Objects.requireNonNull(kinds, "kinds"));
        if (kinds.isEmpty()) {
            throw new IllegalArgumentException("a pull must ask for at least one kind of record");
        }
        if (limit < 1 || limit > SyncLimits.MAX_RECORDS_PER_MESSAGE) {
            throw new IllegalArgumentException(
                    "limit must be from 1 to " + SyncLimits.MAX_RECORDS_PER_MESSAGE + ": " + limit);
        }
    }

    /** Returns a request for everything, for a device that has never pulled. */
    public static PullRequest first(int limit) {
        return new PullRequest(Optional.empty(), limit, ALL_KINDS);
    }

    /** Returns a request for what changed after {@code cursor}. */
    public static PullRequest after(Cursor cursor, int limit) {
        return new PullRequest(Optional.of(Objects.requireNonNull(cursor, "cursor")), limit, ALL_KINDS);
    }

    /** Returns this request limited to {@code kinds}. */
    public PullRequest only(Set<RecordKind> kinds) {
        return new PullRequest(after, limit, kinds);
    }

    /** Returns the position in {@code hub}'s sequence to continue from. */
    public long positionFor(ReplicaId hub) {
        return after.map(cursor -> cursor.positionFor(hub)).orElse(0L);
    }
}
