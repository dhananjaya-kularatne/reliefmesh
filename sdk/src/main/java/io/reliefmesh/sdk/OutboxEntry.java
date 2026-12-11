package io.reliefmesh.sdk;

import io.reliefmesh.model.ReliefRecord;
import java.util.Objects;

/**
 * A change made on the device that no hub has confirmed yet.
 *
 * @param sequence the entry's place in the outbox, from 1, increasing and never reused
 * @param change   the record delta to send
 */
public record OutboxEntry(long sequence, ReliefRecord change) {

    public OutboxEntry {
        if (sequence < 1) {
            throw new IllegalArgumentException("sequence must be at least 1: " + sequence);
        }
        Objects.requireNonNull(change, "change");
    }
}
