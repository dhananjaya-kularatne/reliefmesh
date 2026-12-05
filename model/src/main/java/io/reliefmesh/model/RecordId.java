package io.reliefmesh.model;

import io.reliefmesh.crdt.clock.PhysicalClock;
import java.util.Objects;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * The ID of a relief record: a version 7 UUID, created on the device that creates the record.
 *
 * <p>Devices create records while offline, so there is no server to hand out IDs. A version 7
 * UUID needs none: it is 48 bits of creation time in milliseconds followed by 74 random bits.
 * Two devices picking the same ID would need the same millisecond and the same 74 random
 * bits, which in practice never happens. Because the time comes first, IDs sort roughly by
 * creation time, which keeps database indexes compact.
 *
 * <p>Layout (RFC 9562), from the most significant bit:
 * <pre>
 *   48 bits  unix time in milliseconds
 *    4 bits  version, always 0111 (7)
 *   12 bits  random
 *    2 bits  variant, always 10
 *   62 bits  random
 * </pre>
 *
 * @param value the UUID, which must be version 7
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
     * Creates a new ID from the current time of {@code clock} and bits from {@code random}.
     *
     * <p>Both are passed in so tests and the simulation can make IDs reproducible. Production
     * code passes the system clock and a {@link java.security.SecureRandom}.
     *
     * @throws IllegalArgumentException if the clock is before 1970 or past the year 10889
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
     * Orders IDs by their bits read as unsigned numbers, which is creation time first. This is
     * also the order of their text forms. {@link UUID#compareTo} is not used because it treats
     * the bits as signed.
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
