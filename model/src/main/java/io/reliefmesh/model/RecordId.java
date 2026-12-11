package io.reliefmesh.model;

import io.reliefmesh.crdt.clock.PhysicalClock;
import java.util.Objects;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * A record ID: a version 7 UUID made on the device, so no server is needed. IDs sort by creation
 * time.
 */
public record RecordId(UUID value) implements Comparable<RecordId> {

    private static final long MAX_MILLIS = (1L << 48) - 1;

    public RecordId {
        Objects.requireNonNull(value, "value");
        if (value.version() != 7 || value.variant() != 2) {
            throw new IllegalArgumentException("not a version 7 UUID: " + value);
        }
    }

    /**
     * Creates a new ID from the clock and random bits, both passed in so tests are reproducible.
     */
    public static RecordId generate(PhysicalClock clock, RandomGenerator random) {
        long millis = clock.currentTimeMillis();
        if (millis < 0 || millis > MAX_MILLIS) {
            throw new IllegalArgumentException("time does not fit in a version 7 UUID: " + millis);
        }
        long randomA = random.nextLong() & 0xFFFL;
        long randomB = random.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL;

        long mostSignificant = (millis << 16) | 0x7000L | randomA;
        long leastSignificant = 0x8000_0000_0000_0000L | randomB;
        return new RecordId(new UUID(mostSignificant, leastSignificant));
    }

    /** Reads an ID from its usual text form, such as {@code 019ae0f4-6a2b-7c3d-8e4f-0123456789ab}. */
    public static RecordId parse(String text) {
        return new RecordId(UUID.fromString(Objects.requireNonNull(text, "text")));
    }

    /** Returns the time the ID was created, in milliseconds since the epoch. */
    public long createdAtMillis() {
        return value.getMostSignificantBits() >>> 16;
    }

    /**
     * Orders IDs as unsigned numbers, which is creation time first. {@link UUID#compareTo} is
     * signed.
     */
    @Override
    public int compareTo(RecordId other) {
        int byHigh = Long.compareUnsigned(
                value.getMostSignificantBits(), other.value.getMostSignificantBits());
        return byHigh != 0
                ? byHigh
                : Long.compareUnsigned(value.getLeastSignificantBits(), other.value.getLeastSignificantBits());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
