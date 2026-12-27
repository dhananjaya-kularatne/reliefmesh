package io.reliefmesh.harness;

import io.reliefmesh.crdt.clock.PhysicalClock;

/** Time in the harness. It moves only when the {@link Scheduler} moves it, never backwards. */
public final class SimulatedClock implements PhysicalClock {

    private long now;

    public SimulatedClock(long start) {
        this.now = start;
    }

    @Override
    public long currentTimeMillis() {
        return now;
    }

    void advanceTo(long time) {
        if (time < now) {
            throw new IllegalArgumentException("time cannot go back from " + now + " to " + time);
        }
        now = time;
    }
}
