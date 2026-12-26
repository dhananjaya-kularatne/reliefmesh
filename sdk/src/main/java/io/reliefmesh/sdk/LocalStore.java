package io.reliefmesh.sdk;

import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.model.Priority;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** A device's records, outbox and cursors. Each change is all or nothing. Not thread-safe. */
public interface LocalStore extends AutoCloseable {

    /** Saves a local change: merges it into its record and adds it to the outbox, together. */
    void applyLocal(ReliefRecord change);

    /** Saves records pulled for {@code priority} and its cursor, keeping changes not yet sent. */
    void applyPulled(Priority priority, List<ReliefRecord> records, Cursor cursor);

    /** Returns the device's copy of the record with {@code id}, or empty if it has none. */
    Optional<ReliefRecord> get(RecordId id);

    /** Returns every record the device has, ordered by ID, which is creation time first. */
    List<ReliefRecord> records();

    /** Returns up to {@code limit} outbox entries: urgent ones first, then oldest first. */
    List<OutboxEntry> outbox(int limit);

    /** Returns how many changes are waiting in the outbox. */
    int outboxSize();

    /** Removes the outbox entries with these sequences, once the hub stored them. */
    void acknowledge(Collection<Long> sequences);

    /** Returns where the last pull for {@code priority} ended, or empty if there was none. */
    Optional<Cursor> cursor(Priority priority);

    /**
     * Returns when the pull the records are up to date with began (epoch millis), or empty if
     * that is not known.
     */
    Optional<Long> lastPulled();

    /** Notes that the records are up to date with a pull begun at {@code startedAt}. */
    void pulled(long startedAt);

    /**
     * Drops every pulled record and cursor and rebuilds the records from the outbox, so the next
     * pull downloads everything. Counts as a pull begun at {@code startedAt}.
     */
    void reset(long startedAt);

    /**
     * Returns the latest timestamp of a change made here, so the clock can resume after a restart.
     */
    Optional<HlcTimestamp> lastIssued();

    /** Releases the store's resources, such as its database connection. */
    @Override
    void close();
}
