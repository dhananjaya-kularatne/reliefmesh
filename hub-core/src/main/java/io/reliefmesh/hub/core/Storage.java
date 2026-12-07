package io.reliefmesh.hub.core;

import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.ReliefRecord;
import java.util.List;
import java.util.Optional;

/**
 * Where a hub keeps its records.
 *
 * <p>Storage is behind an interface so the hub logic runs the same way on PostgreSQL in
 * production and in memory in tests and the simulation. Every implementation must pass the
 * same contract tests, so the simulation never tests behaviour that production does not have.
 *
 * <p>Each record has a position: when it last changed, counted in changes this hub has
 * stored. Devices pull by position ("everything after 17"), so a record that changes again
 * moves to the end of the sequence and is sent again.
 *
 * <p>Implementations are not required to be thread-safe. A hub calls its storage from one
 * thread at a time, which also guarantees that positions become visible in order: a device
 * can never see position 18 while position 17 is still being written, and then skip 17.
 *
 * <p>Implementations never hide a failure to store. If storing fails, {@link #merge} throws,
 * and the hub must not tell the device its changes are stored.
 */
public interface Storage {

    /**
     * Merges {@code changes} into the stored records, all of them or none.
     *
     * <p>A change to a record that is not stored yet stores it. Each record that ends up
     * different gets the next position, once, even if several changes in the batch belong to
     * it; positions follow the order in which records first appear in the batch. A change
     * that leaves its record as it was, such as one received twice, gets no new position, so
     * devices are not sent the record again.
     *
     * @throws IllegalArgumentException if a change cannot be merged with the stored record,
     *                                  for example because it claims a different kind; then
     *                                  nothing is stored
     */
    void merge(List<ReliefRecord> changes);

    /** Returns the stored record with {@code id}, or empty if there is none. */
    Optional<ReliefRecord> get(RecordId id);

    /**
     * Returns the records whose position is greater than {@code position}, lowest position
     * first, at most {@code limit} of them.
     *
     * @throws IllegalArgumentException if {@code position} is negative or {@code limit} is
     *                                  less than 1
     */
    List<StoredRecord> changedAfter(long position, int limit);

    /** Returns the highest position given so far, 0 if nothing is stored. */
    long lastPosition();
}
