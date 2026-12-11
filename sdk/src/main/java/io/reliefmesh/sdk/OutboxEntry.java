package io.reliefmesh.sdk;

import io.reliefmesh.model.ReliefRecord;
import java.util.Objects;

/** A change no hub has confirmed yet, with its place in the outbox (from 1, never reused). */
public record OutboxEntry(long sequence, ReliefRecord change) {

    public OutboxEntry {
        if (sequence < 1) {
            throw new IllegalArgumentException("sequence must be at least 1: " + sequence);
        }
        Objects.requireNonNull(change, "change");
    }
}
