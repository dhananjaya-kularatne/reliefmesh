package io.reliefmesh.hub.core;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.SyncLimits;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Brings a hub up to date with its neighbour hubs, by pulling what changed there since last time.
 * Records that change nothing get no new position, so they never bounce back. Not thread-safe.
 */
public final class PeerSync {

    private final ReplicaId self;
    private final Storage storage;
    private final PeerCursors cursors;

    public PeerSync(ReplicaId self, Storage storage, PeerCursors cursors) {
        this.self = Objects.requireNonNull(self, "self");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.cursors = Objects.requireNonNull(cursors, "cursors");
    }

    /** Returns the request for the next page from {@code peer}. */
    public PullRequest nextRequest(ReplicaId peer) {
        requireOther(peer);
        return cursors.get(peer)
                .map(cursor -> PullRequest.after(cursor, SyncLimits.MAX_RECORDS_PER_MESSAGE))
                .orElseGet(() -> PullRequest.first(SyncLimits.MAX_RECORDS_PER_MESSAGE));
    }

    /**
     * Merges a page pulled from {@code peer}, then saves its cursor. A crash in between only means
     * pulling the page again, and merging it twice changes nothing.
     */
    public void apply(ReplicaId peer, PullResponse page) {
        requireOther(peer);
        if (!page.cursor().hub().equals(peer)) {
            throw new IllegalStateException("asked " + peer + " but " + page.cursor().hub() + " answered");
        }
        storage.merge(page.records());
        cursors.put(page.cursor());
    }

    /** Pulls every page {@code peer} has for this hub, and returns how many records arrived. */
    public int catchUp(ReplicaId peer, PeerLink link) {
        return catchUp(peer, link, Runnable::run);
    }

    /**
     * Like {@link #catchUp(ReplicaId, PeerLink)}, but runs the storage work on {@code hub}, so the
     * wait for the network does not hold up the hub.
     */
    public int catchUp(ReplicaId peer, PeerLink link, Executor hub) {
        int received = 0;
        PullResponse page;
        do {
            PullRequest request = on(hub, () -> nextRequest(peer));
            page = link.pull(request);
            PullResponse pulled = page;
            PullRequest next = on(hub, () -> {
                apply(peer, pulled);
                return nextRequest(peer);
            });
            received += page.records().size();
            // Without this, a peer that never moves on would keep this hub pulling forever.
            if (page.hasMore() && next.positionFor(peer) <= request.positionFor(peer)) {
                throw new IllegalStateException(peer + " has more to send but did not move on");
            }
        } while (page.hasMore());
        return received;
    }

    private static <T> T on(Executor executor, Supplier<T> work) {
        try {
            return CompletableFuture.supplyAsync(work, executor).join();
        } catch (CompletionException e) {
            throw e.getCause() instanceof RuntimeException failure ? failure : e;
        }
    }

    private void requireOther(ReplicaId peer) {
        if (self.equals(Objects.requireNonNull(peer, "peer"))) {
            throw new IllegalArgumentException("a hub cannot pull from itself: " + peer);
        }
    }
}
