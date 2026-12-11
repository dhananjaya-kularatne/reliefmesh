package io.reliefmesh.sdk;

import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import java.util.List;
import java.util.Optional;

/** A device's records, outbox and cursor. Each change is all or nothing. Not thread-safe. */
public interface LocalStore extends AutoCloseable {

    /** Saves a local change: merges it into its record and adds it to the outbox, together. */
    void applyLocal(ReliefRecord change);

    /** Saves pulled records and the cursor. Merging keeps changes not yet sent. */
    void applyPulled(List<ReliefRecord> records, Cursor cursor);

    /** Returns the device's copy of the record with {@code id}, or empty if it has none. */
    Optional<ReliefRecord> get(RecordId id);

    /** Returns every record the device has, ordered by ID, which is creation time first. */
    List<ReliefRecord> records();

    /** Returns the oldest {@code limit} outbox entries, oldest first. */
    List<OutboxEntry> outbox(int limit);

    /** Returns how many changes are waiting in the outbox. */
    int outboxSize();

    /** Removes outbox entries up to and including {@code sequence}, once the hub stored them. */
    void acknowledge(long sequence);

    /** Returns where the last pull ended, or empty if the device has never pulled. */
    Optional<Cursor> cursor();

    /**
     * Returns the latest timestamp of a change made here, so the clock can resume after a restart.
     */
    Optional<HlcTimestamp> lastIssued();

    /** Releases the store's resources, such as its database connection. */
    @Override
    void close();
}
