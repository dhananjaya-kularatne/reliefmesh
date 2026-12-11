package io.reliefmesh.sdk;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HybridLogicalClock;
import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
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
 * <p>Thread-safe: an app may change records on one thread while another syncs.
 */
public final class Device {

    private final ReplicaId id;
    private final LocalStore store;
    private final PhysicalClock physicalClock;
    private final RandomGenerator random;
    private final HybridLogicalClock clock;
    private final ReentrantLock lock = new ReentrantLock();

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
            store.applyLocal(require(recordId).setDelta(field, value, clock.now()));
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
            store.applyLocal(require(recordId).clearDelta(field, clock.now()));
        } finally {
            lock.unlock();
        }
    }

    private ReliefRecord require(RecordId recordId) {
        return store.get(Objects.requireNonNull(recordId, "recordId"))
                .orElseThrow(() -> new IllegalArgumentException("this device has no record " + recordId));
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
