package io.reliefmesh.hub.core;

import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Where a hub keeps its records. Each record has a position that moves to the end when it changes.
 * Not thread-safe.
 */
public interface Storage {

    /**
     * Merges {@code changes}, all or none. Each record that changes gets one new position;
     * unchanged ones get none. Fields that {@link Tombstones#admit} rules out are left out.
     */
    void merge(List<ReliefRecord> changes, Source source);

    /** Merges records from another hub. */
    default void merge(List<ReliefRecord> changes) {
        merge(changes, Source.HUB);
    }

    /** Returns the stored record with {@code id}, or empty if there is none. */
    Optional<ReliefRecord> get(RecordId id);

    /**
     * Returns up to {@code limit} records of {@code kinds} with a position after {@code position},
     * lowest first.
     */
    List<StoredRecord> changedAfter(long position, int limit, Set<RecordKind> kinds);

    /** Returns up to {@code limit} records of any kind with a position after {@code position}. */
    default List<StoredRecord> changedAfter(long position, int limit) {
        return changedAfter(position, limit, Set.of(RecordKind.values()));
    }

    /** Returns the highest position given so far, 0 if nothing is stored. */
    long lastPosition();

    /**
     * Removes the tombstones of up to {@code limit} records at or before {@code position} that have
     * not changed since {@code changedBefore} (epoch millis). Returns how many; positions stay.
     */
    int removeTombstones(long position, long changedBefore, int limit);
}
