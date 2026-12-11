package io.reliefmesh.hub.core;

import io.reliefmesh.model.ReliefRecord;
import java.util.Objects;

/** A merged record and its position in the hub's sequence of changes, from 1. */
public record StoredRecord(ReliefRecord record, long position) {

    public StoredRecord {
        Objects.requireNonNull(record, "record");
        if (position < 1) {
            throw new IllegalArgumentException("position must be at least 1: " + position);
        }
    }
}
