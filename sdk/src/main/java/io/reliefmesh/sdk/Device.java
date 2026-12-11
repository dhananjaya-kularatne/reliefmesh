package io.reliefmesh.sdk;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.ClockDriftException;
import io.reliefmesh.crdt.clock.HybridLogicalClock;
import io.reliefmesh.crdt.clock.PhysicalClock;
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
 * A volunteer's device: what an app uses to create and change relief records, with or
 * without a connection.
 *
 * <p>Every change is saved on the device straight away and added to its outbox, to be sent the
 * next time the device syncs. The device stamps each change with its hybrid logical clock,
 * which continues from the last timestamp it issued after a restart, so a newer change always
 * wins over an older one from the same device, even if the device's clock was reset.
 *
 * <p>Thread-safe: an app may change records on one thread while another syncs. A sync does
 * not block changes while it waits for the network.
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
     * Opens a device on {@code store}.
     *
     * @param id            the device's ID, which must stay the same for the same store
     * @param store         where the device keeps its records
     * @param physicalClock the device's clock; {@link PhysicalClock#system()} on a real device
     * @param random        the source of record IDs; a {@link java.security.SecureRandom} on a
     *                      real device
     * @param maxDrift      how far ahead of this device's clock another device's timestamps
     *                      may be before they are refused
     * @throws IllegalArgumentException if the store holds changes made by another device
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

    /**
     * Creates a record with {@code values} set and returns its ID.
     *
     * @throws IllegalArgumentException if a field does not belong to {@code kind} or a value
     *                                  does not fit its field; then nothing is saved
     */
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

    /**
     * Sets {@code field} of a record to {@code value}.
     *
     * @throws IllegalArgumentException if the device has no such record, the field does not
     *                                  belong to it or the value does not fit the field
     */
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

    /**
     * Clears {@code field} of a record.
     *
     * @throws IllegalArgumentException if the device has no such record or the field does not
     *                                  belong to it
     */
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
     * Moves the clock past the latest timestamp in {@code record}, so a change made after
     * seeing it wins over it, even if this device's clock is behind the device that wrote it.
     * Done just before each change rather than when records arrive, so it also holds after a
     * restart, when the clock resumes from this device's own last change.
     *
     * <p>A timestamp too far in the future (more than {@code maxDrift} ahead) is not adopted:
     * one device with a broken clock must not drag every other clock forward. The record is
     * still kept, because the hub already accepted it, but a change made here may then lose to
     * it until real time catches up.
     */
    private void observe(ReliefRecord record) {
        InMemoryLocalStore.latestIn(record).ifPresent(latest -> {
            try {
                clock.update(latest);
            } catch (ClockDriftException tooFarAhead) {
                // Kept as it is; see above.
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
     * Syncs with a hub: sends every change waiting in the outbox, then receives every record
     * that changed on the hub since the last sync.
     *
     * <p>Changes are sent in batches, and each batch leaves the outbox once the hub confirms
     * it. Received records are saved page by page together with the cursor, so the next sync
     * continues where this one ended.
     *
     * <p>If the connection fails, the exception is thrown and what finished before it stays
     * done. Nothing is lost: unconfirmed changes stay in the outbox and are sent again at the
     * next sync, which is safe because a hub merging a change twice changes nothing. Changes
     * may be made while a sync runs; they are sent by this sync or the next one.
     *
     * @return how many changes were sent and how many records were received
     * @throws IllegalStateException if the hub's answer does not match what was sent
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
            long last = batch.getLast().sequence();
            locked(() -> {
                store.acknowledge(last);
                return null;
            });
            pushed += batch.size();
        }
    }

    private int pull(SyncTransport transport) {
        int pulled = 0;
        PullResponse response;
        do {
            Optional<Cursor> cursor = locked(store::cursor);
            PullRequest request = cursor
                    .map(after -> PullRequest.after(after, SyncLimits.MAX_RECORDS_PER_MESSAGE))
                    .orElseGet(() -> PullRequest.first(SyncLimits.MAX_RECORDS_PER_MESSAGE));
            response = transport.pull(request);
            PullResponse page = response;
            locked(() -> {
                store.applyPulled(page.records(), page.cursor());
                return null;
            });
            pulled += page.records().size();
        } while (response.hasMore());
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
