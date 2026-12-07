package io.reliefmesh.hub.core;

import io.reliefmesh.model.ReliefRecord;
import java.util.Objects;

/**
 * A record as a hub stores it: the merged record and its position in the hub's sequence of
 * changes.
 *
 * @param record   the merged record
 * @param position when the record last changed, counted in changes stored by this hub; from 1
 */
public record StoredRecord(ReliefRecord record, long position) {

    public StoredRecord {
        Objects.requireNonNull(record, "record");
        if (position < 1) {
            throw new IllegalArgumentException("position must be at least 1: " + position);
        }
    }
}
