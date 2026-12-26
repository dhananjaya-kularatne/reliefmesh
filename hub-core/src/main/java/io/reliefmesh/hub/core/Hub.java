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
 * A hub's sync logic in plain Java: it takes in pushed changes and hands out what changed since a
 * pull. Not thread-safe.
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

    /** Stores a device's changes, all or none, and answers only once they are stored. */
    public PushResponse push(PushRequest request) {
        storage.merge(request.changes(), Source.DEVICE);
        return new PushResponse(request.changes().size());
    }

    /**
     * Returns the records that changed after the request's cursor, and the cursor to continue from.
     */
    public PullResponse pull(PullRequest request) {
        long from = request.positionFor(id);

        // Ask for one more than the limit: if it exists, the device has more to pull.
        List<StoredRecord> page = storage.changedAfter(from, request.limit() + 1, request.kinds());
        boolean hasMore = page.size() > request.limit();
        List<StoredRecord> returned = hasMore ? page.subList(0, request.limit()) : page;

        long end = returned.isEmpty() ? from : returned.getLast().position();
        return new PullResponse(
                returned.stream().map(StoredRecord::record).toList(), new Cursor(id, end), hasMore);
    }
}
