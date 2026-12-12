package io.reliefmesh.sdk;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.ClockDriftException;
import io.reliefmesh.crdt.clock.HybridLogicalClock;
import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.model.Priority;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import io.reliefmesh.sync.SyncLimits;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;

/**
 * A volunteer's device: creates and changes records offline and syncs them with a hub. Thread-safe.
 */
public final class Device {

    private final ReplicaId id;
    private final LocalStore store;
    private final PhysicalClock physicalClock;
    private final RandomGenerator random;
    private final HybridLogicalClock clock;
    private final ReentrantLock lock = new ReentrantLock();
    private final ReentrantLock syncLock = new ReentrantLock();

    /**
     * Opens a device on {@code store}. Throws if the store holds changes made by another device.
     */
    public Device(ReplicaId id, LocalStore store, PhysicalClock physicalClock, RandomGenerator random,
                  Duration maxDrift) {
        this.id = Objects.requireNonNull(id, "id");
        this.store = Objects.requireNonNull(store, "store");
        this.physicalClock = Objects.requireNonNull(physicalClock, "physicalClock");
        this.random = Objects.requireNonNull(random, "random");
        this.clock = store.lastIssued()
                .map(last -> HybridLogicalClock.resume(id, physicalClock, maxDrift, last))
                .orElseGet(() -> new HybridLogicalClock(id, physicalClock, maxDrift));
    }

    /** Returns the device's ID. */
    public ReplicaId id() {
        return id;
    }

    /** Creates a record with {@code values} set and returns its ID. */
    public RecordId create(RecordKind kind, Map<String, String> values) {
        lock.lock();
        try {
            RecordId recordId = RecordId.generate(physicalClock, random);
            store.applyLocal(ReliefRecord.create(recordId, kind, values, clock.now()));
            return recordId;
        } finally {
            lock.unlock();
        }
    }

    /** Sets {@code field} of a record to {@code value}. */
    public void set(RecordId recordId, String field, String value) {
        lock.lock();
        try {
            ReliefRecord record = require(recordId);
            observe(record);
            store.applyLocal(record.setDelta(field, value, clock.now()));
        } finally {
            lock.unlock();
        }
    }

    /** Clears {@code field} of a record. */
    public void clear(RecordId recordId, String field) {
        lock.lock();
        try {
            ReliefRecord record = require(recordId);
            observe(record);
            store.applyLocal(record.clearDelta(field, clock.now()));
        } finally {
            lock.unlock();
        }
    }

    private ReliefRecord require(RecordId recordId) {
        return store.get(Objects.requireNonNull(recordId, "recordId"))
                .orElseThrow(() -> new IllegalArgumentException("this device has no record " + recordId));
    }

    /**
     * Moves the clock past the record's latest timestamp, so a change made after seeing it wins.
     * Timestamps too far ahead are ignored.
     */
    private void observe(ReliefRecord record) {
        InMemoryLocalStore.latestIn(record).ifPresent(latest -> {
            try {
                clock.update(latest);
            } catch (ClockDriftException tooFarAhead) {
                // Too far ahead: not adopted, so one broken clock cannot drag ours forward.
            }
        });
    }

    /** Returns the device's copy of a record, or empty if it has none. */
    public Optional<ReliefRecord> get(RecordId recordId) {
        lock.lock();
        try {
            return store.get(recordId);
        } finally {
            lock.unlock();
        }
    }

    /** Returns every record on the device, oldest first. */
    public List<ReliefRecord> records() {
        lock.lock();
        try {
            return store.records();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Sends the outbox, then pulls what changed on the hub, urgent records first both ways.
     * A failed sync loses nothing; unsent changes go next time.
     */
    public SyncResult sync(SyncTransport transport) {
        Objects.requireNonNull(transport, "transport");
        syncLock.lock();
        try {
            int pushed = push(transport);
            int pulled = pull(transport);
            return new SyncResult(pushed, pulled);
        } finally {
            syncLock.unlock();
        }
    }

    private int push(SyncTransport transport) {
        int pushed = 0;
        while (true) {
            List<OutboxEntry> batch = locked(() -> store.outbox(SyncLimits.MAX_RECORDS_PER_MESSAGE));
            if (batch.isEmpty()) {
                return pushed;
            }
            PushResponse response = transport.push(new PushRequest(batch.stream().map(OutboxEntry::change).toList()));
            if (response.accepted() != batch.size()) {
                throw new IllegalStateException(
                        "the hub accepted " + response.accepted() + " of " + batch.size() + " changes");
            }
            List<Long> sent = batch.stream().map(OutboxEntry::sequence).toList();
            locked(() -> {
                store.acknowledge(sent);
                return null;
            });
            pushed += batch.size();
        }
    }

    // Urgent kinds first, each priority with its own cursor: a record never changes kind.
    private int pull(SyncTransport transport) {
        int pulled = 0;
        for (Priority priority : Priority.values()) {
            PullResponse response;
            do {
                Optional<Cursor> cursor = locked(() -> store.cursor(priority));
                PullRequest request = cursor
                        .map(after -> PullRequest.after(after, SyncLimits.MAX_RECORDS_PER_MESSAGE))
                        .orElseGet(() -> PullRequest.first(SyncLimits.MAX_RECORDS_PER_MESSAGE))
                        .only(priority.kinds());
                response = transport.pull(request);
                PullResponse page = response;
                locked(() -> {
                    store.applyPulled(priority, page.records(), page.cursor());
                    return null;
                });
                pulled += page.records().size();
            } while (response.hasMore());
        }
        return pulled;
    }

    private <T> T locked(Supplier<T> work) {
        lock.lock();
        try {
            return work.get();
        } finally {
            lock.unlock();
        }
    }

    /** Returns how many changes are waiting to be sent. */
    public int pendingChanges() {
        lock.lock();
        try {
            return store.outboxSize();
        } finally {
            lock.unlock();
        }
    }
}
