package io.reliefmesh.sync;

/** Limits that keep every sync message small enough to send over a weak connection. */
public final class SyncLimits {

    /** The most records one message may carry, so a dropped connection loses little work. */
    public static final int MAX_RECORDS_PER_MESSAGE = 1_000;

    private SyncLimits() {
    }

    static void requireBatchSize(int size, String what) {
        if (size > MAX_RECORDS_PER_MESSAGE) {
            throw new IllegalArgumentException(
                    what + " has " + size + " records, more than " + MAX_RECORDS_PER_MESSAGE);
        }
    }
}
