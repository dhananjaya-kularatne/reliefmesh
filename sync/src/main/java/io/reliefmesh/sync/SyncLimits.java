package io.reliefmesh.sync;

import java.time.Duration;

/** Limits that every device and hub keep to, so sync stays small and safe. */
public final class SyncLimits {

    /** The most records one message may carry, so a dropped connection loses little work. */
    public static final int MAX_RECORDS_PER_MESSAGE = 1_000;

    /**
     * How long a record must stay unchanged at a hub before the hub may remove its cleared fields,
     * once every hub holds them.
     */
    public static final Duration TOMBSTONE_HORIZON = Duration.ofDays(60);

    /**
     * A device that has not finished a pull for this long downloads everything again. It is well
     * inside {@link #TOMBSTONE_HORIZON}, so clocks that disagree by days are still safe.
     */
    public static final Duration RESYNC_AFTER = Duration.ofDays(30);

    private SyncLimits() {
    }

    static void requireBatchSize(int size, String what) {
        if (size > MAX_RECORDS_PER_MESSAGE) {
            throw new IllegalArgumentException(
                    what + " has " + size + " records, more than " + MAX_RECORDS_PER_MESSAGE);
        }
    }
}
