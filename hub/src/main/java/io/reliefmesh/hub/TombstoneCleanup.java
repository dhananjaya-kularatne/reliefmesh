package io.reliefmesh.hub;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.hub.core.PeerSync;
import io.reliefmesh.hub.core.Storage;
import io.reliefmesh.hub.core.TombstoneCollector;
import io.reliefmesh.sync.SyncLimits;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/** Removes tombstones every hub in the region holds, once an hour. Off when no region is set. */
final class TombstoneCleanup implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(TombstoneCleanup.class);
    static final Duration INTERVAL = Duration.ofHours(1);

    private final TombstoneCollector collector;
    private final HubThread hubThread;
    private ScheduledExecutorService schedule;

    TombstoneCleanup(HubProperties properties, PeerSync sync, Storage storage, HubThread hubThread,
                     PhysicalClock clock) {
        this.hubThread = Objects.requireNonNull(hubThread, "hubThread");
        this.collector = properties.region().isEmpty() ? null : new TombstoneCollector(sync, storage,
                properties.region().stream().map(ReplicaId::of).collect(Collectors.toSet()),
                SyncLimits.TOMBSTONE_HORIZON, clock);
    }

    /** Removes every tombstone that may go now, and returns from how many records. */
    int cleanUp() {
        if (collector == null) {
            return 0;
        }
        try {
            int removed = collector.collect(hubThread.executor());
            if (removed > 0) {
                log.info("removed tombstones from {} records", removed);
            }
            return removed;
        } catch (RuntimeException e) {
            log.error("tombstone cleanup failed", e);
            return 0;
        }
    }

    @Override
    public synchronized void start() {
        if (collector == null || schedule != null) {
            return;
        }
        schedule = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("tombstone-cleanup").factory());
        schedule.scheduleWithFixedDelay(this::cleanUp, INTERVAL.toMillis(), INTERVAL.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public synchronized void stop() {
        if (schedule != null) {
            schedule.shutdownNow();
            schedule = null;
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return schedule != null;
    }
}
