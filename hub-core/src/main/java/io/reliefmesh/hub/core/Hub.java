package io.reliefmesh.hub.core;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import java.util.List;
import java.util.Objects;

/**
 * A district hub's sync logic: it takes in the changes devices push and hands out what
 * changed since a device's last pull.
 *
 * <p>Plain Java with no framework, network or database code. The {@code hub} service wires it
 * to gRPC and PostgreSQL; tests and the simulation wire it to {@link InMemoryStorage} and call
 * it directly.
 *
 * <p>Not thread-safe: calls must come from one thread at a time. This is what keeps positions
 * in order, as {@link Storage} explains.
 */
public final class Hub {

    private final ReplicaId id;
    private final Storage storage;

    public Hub(ReplicaId id, Storage storage) {
        this.id = Objects.requireNonNull(id, "id");
        this.storage = Objects.requireNonNull(storage, "storage");
    }

    /** Returns this hub's ID, which names the sequence its cursors refer to. */
    public ReplicaId id() {
        return id;
    }

    /**
     * Merges a device's changes and stores them, all or none. Returns only once they are
     * stored, so the device may then remove them from its outbox.
     *
     * @throws IllegalArgumentException if a change cannot be merged with the stored record;
     *                                  then nothing is stored
     */
    public PushResponse push(PushRequest request) {
        storage.merge(request.changes());
        return new PushResponse(request.changes().size());
    }

    /**
     * Returns the records that changed after the request's cursor, lowest position first, and
     * the cursor to continue from.
     */
    public PullResponse pull(PullRequest request) {
        long from = request.positionFor(id);

        // Ask for one more than the limit: if it exists, the device has more to pull.
        List<StoredRecord> page = storage.changedAfter(from, request.limit() + 1);
        boolean hasMore = page.size() > request.limit();
        List<StoredRecord> returned = hasMore ? page.subList(0, request.limit()) : page;

        long end = returned.isEmpty() ? from : returned.getLast().position();
        return new PullResponse(
                returned.stream().map(StoredRecord::record).toList(), new Cursor(id, end), hasMore);
    }
}
