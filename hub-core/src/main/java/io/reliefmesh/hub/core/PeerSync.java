package io.reliefmesh.hub.core;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.VersionVector;
import io.reliefmesh.sync.HubKnowledge;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.SyncLimits;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Brings a hub up to date with its neighbour hubs, by pulling what changed there since last time.
 * Records that change nothing get no new position, so they never bounce back. Not thread-safe.
 *
 * <p>It also learns, from each neighbour, how far every hub holds every hub's records. That is
 * kept in memory only: after a restart the hub knows less, which only makes it more careful.
 */
public final class PeerSync {

    private final ReplicaId self;
    private final Storage storage;
    private final PeerCursors cursors;
    // holds.get(h).get(o): hub h holds hub o's records up to that position. Own row included.
    private final Map<ReplicaId, VersionVector> holds = new HashMap<>();

    public PeerSync(ReplicaId self, Storage storage, PeerCursors cursors) {
        this.self = Objects.requireNonNull(self, "self");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.cursors = Objects.requireNonNull(cursors, "cursors");
    }

    /** Returns this hub's ID. */
    public ReplicaId self() {
        return self;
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
        storage.merge(page.records(), Source.HUB);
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
        // Asked before pulling: once every page is in, this hub holds all the neighbour held then.
        Optional<HubKnowledge> known = link.knowledge();
        known.ifPresent(knowledge -> requireFrom(peer, knowledge));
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
        known.ifPresent(knowledge -> run(hub, () -> learn(peer, knowledge)));
        return received;
    }

    /** Returns what this hub knows each hub holds, to share with its neighbours. */
    public HubKnowledge knowledge() {
        Map<ReplicaId, VersionVector> rows = new HashMap<>(holds);
        VersionVector own = rows.getOrDefault(self, VersionVector.empty())
                .merge(VersionVector.of(Map.of(self, storage.lastPosition())));
        rows.put(self, own);
        return new HubKnowledge(self, rows);
    }

    /**
     * Returns the position up to which every hub in {@code region} holds this hub's records. A
     * record at or below it is held everywhere, as it is here or newer.
     */
    public long heldEverywhere(Set<ReplicaId> region) {
        long held = storage.lastPosition();
        for (ReplicaId other : region) {
            if (!other.equals(self)) {
                VersionVector row = holds.get(other);
                held = Math.min(held, row == null ? 0 : row.get(self));
            }
        }
        return held;
    }

    /** Takes in what {@code peer} knew when this hub started pulling everything it had. */
    private void learn(ReplicaId peer, HubKnowledge knowledge) {
        knowledge.holds().forEach((holder, row) -> {
            if (!holder.equals(self)) {
                holds.merge(holder, row, VersionVector::merge);
            }
        });
        // This hub now holds all the neighbour held, except its own records, which it knows best.
        Map<ReplicaId, Long> fromPeer = new HashMap<>(knowledge.holds()
                .getOrDefault(peer, VersionVector.empty()).counters());
        fromPeer.remove(self);
        holds.merge(self, VersionVector.of(fromPeer), VersionVector::merge);
    }

    private static void requireFrom(ReplicaId peer, HubKnowledge knowledge) {
        if (!knowledge.hub().equals(peer)) {
            throw new IllegalStateException("asked " + peer + " but " + knowledge.hub() + " answered");
        }
    }

    private static void run(Executor executor, Runnable work) {
        on(executor, () -> {
            work.run();
            return null;
        });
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
