package io.reliefmesh.sdk;

import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import java.util.List;
import java.util.Optional;

/**
 * What a device keeps: its copy of the records, the outbox of changes no hub has confirmed
 * yet, and where its last pull ended.
 *
 * <p>Storage is behind an interface so the same device code runs on SQLite on a real device
 * and in memory in tests and the simulator. Both implementations pass the same contract tests.
 *
 * <p>Each method that changes something does so completely or not at all. A local change, for
 * example, is merged into its record and added to the outbox together: a device that crashes
 * in between never shows a change it will not send, or sends one it does not show.
 *
 * <p>Implementations are not thread-safe. {@link Device} calls its store from one thread at a
 * time. Failures to store are never hidden: they throw.
 */
public interface LocalStore extends AutoCloseable {

    /**
     * Saves a change made on this device: merges it into its record, adds it to the end of the
     * outbox and remembers its timestamps, if later, as the latest this device issued.
     *
     * @throws IllegalArgumentException if the change cannot be merged with the stored record;
     *                                  then nothing is stored
     */
    void applyLocal(ReliefRecord change);

    /**
     * Saves records pulled from a hub and the cursor the pull ended at. The records are
     * merged with the device's copies, so changes not yet sent are kept.
     *
     * @throws IllegalArgumentException if a record cannot be merged with the stored one; then
     *                                  nothing is stored
     */
    void applyPulled(List<ReliefRecord> records, Cursor cursor);

    /** Returns the device's copy of the record with {@code id}, or empty if it has none. */
    Optional<ReliefRecord> get(RecordId id);

    /** Returns every record the device has, ordered by ID, which is creation time first. */
    List<ReliefRecord> records();

    /** Returns the oldest {@code limit} outbox entries, oldest first. */
    List<OutboxEntry> outbox(int limit);

    /** Returns how many changes are waiting in the outbox. */
    int outboxSize();

    /**
     * Removes the outbox entries up to and including {@code sequence}, once a hub has
     * confirmed it stored them. Entries added since stay.
     */
    void acknowledge(long sequence);

    /** Returns where the last pull ended, or empty if the device has never pulled. */
    Optional<Cursor> cursor();

    /**
     * Returns the latest timestamp of a change made on this device, or empty if it has made
     * none. A device's clock continues from it after a restart.
     */
    Optional<HlcTimestamp> lastIssued();

    /** Releases the store's resources, such as its database connection. */
    @Override
    void close();
}
