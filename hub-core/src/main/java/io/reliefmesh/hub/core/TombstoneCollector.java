package io.reliefmesh.hub.core;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.PhysicalClock;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

/**
 * Removes tombstones that every hub in the region holds, from records unchanged for the horizon.
 * Devices that pull at least once per horizon still see every tombstone. Not thread-safe.
 */
public final class TombstoneCollector {

    /** How many records one storage call cleans, so no single call runs for long. */
    static final int BATCH = 500;

    private final PeerSync peers;
    private final Storage storage;
    private final Set<ReplicaId> region;
    private final Duration horizon;
    private final PhysicalClock clock;

    /** {@code region} is every hub that holds this hub's records, this hub included. */
    public TombstoneCollector(PeerSync peers, Storage storage, Set<ReplicaId> region, Duration horizon,
                              PhysicalClock clock) {
        this.peers = Objects.requireNonNull(peers, "peers");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.region = Set.copyOf(region);
        this.horizon = Objects.requireNonNull(horizon, "horizon");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (!this.region.contains(peers.self())) {
            throw new IllegalArgumentException("the region " + this.region + " must include " + peers.self());
        }
        if (horizon.isNegative()) {
            throw new IllegalArgumentException("horizon must not be negative: " + horizon);
        }
    }

    /** Removes every tombstone that may go now, and returns from how many records. */
    public int collect() {
        return collect(Runnable::run);
    }

    /** Like {@link #collect()}, but runs each batch on {@code hub}, so devices wait one batch. */
    public int collect(Executor hub) {
        int total = 0;
        int removed;
        do {
            try {
                removed = CompletableFuture.supplyAsync(this::collectBatch, hub).join();
            } catch (CompletionException e) {
                throw e.getCause() instanceof RuntimeException failure ? failure : e;
            }
            total += removed;
        } while (removed == BATCH);
        return total;
    }

    private int collectBatch() {
        long held = peers.heldEverywhere(region);
        return storage.removeTombstones(held, clock.currentTimeMillis() - horizon.toMillis(), BATCH);
    }
}
