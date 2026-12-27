package io.reliefmesh.harness;

import io.reliefmesh.crdt.clock.PhysicalClock;
import java.util.Objects;

/** A node's own clock: simulated time plus an offset that a fault can change, as if set wrong. */
public final class NodeClock implements PhysicalClock {

    private final PhysicalClock base;
    private long offset;

    public NodeClock(PhysicalClock base) {
        this.base = Objects.requireNonNull(base, "base");
    }

    @Override
    public long currentTimeMillis() {
        return base.currentTimeMillis() + offset;
    }

    /** Moves this clock by {@code millis}, forwards or back. */
    public void shift(long millis) {
        offset += millis;
    }

    /** Returns how far this clock is from simulated time. */
    public long offset() {
        return offset;
    }
}
