package io.reliefmesh.sync;

/** Limits that keep every sync message small enough to send over a weak connection. */
public final class SyncLimits {

    /**
     * The most records one message may carry. A device with more changes sends several
     * messages, so a dropped connection loses at most one message's work.
     */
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
