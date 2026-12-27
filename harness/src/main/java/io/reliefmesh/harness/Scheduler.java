package io.reliefmesh.harness;

import java.util.Comparator;
import java.util.Objects;
import java.util.PriorityQueue;

/**
 * Runs actions at simulated times, one at a time and in time order. Actions due at the same time
 * run in the order they were scheduled, so a run never depends on the computer it runs on.
 */
public final class Scheduler {

    private record Event(long time, long sequence, Runnable action) {
    }

    private final SimulatedClock clock;
    private final PriorityQueue<Event> queue = new PriorityQueue<>(
            Comparator.comparingLong(Event::time).thenComparingLong(Event::sequence));
    private long sequence;

    public Scheduler(SimulatedClock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public SimulatedClock clock() {
        return clock;
    }

    /** Runs {@code action} once the clock reaches {@code time}, which must not be in the past. */
    public void at(long time, Runnable action) {
        Objects.requireNonNull(action, "action");
        if (time < clock.currentTimeMillis()) {
            throw new IllegalArgumentException("cannot schedule at " + time + ", before " + clock.currentTimeMillis());
        }
        queue.add(new Event(time, sequence++, action));
    }

    /** Runs {@code action} {@code delay} milliseconds from now. */
    public void after(long delay, Runnable action) {
        at(clock.currentTimeMillis() + delay, action);
    }

    /** Runs every action due by {@code time}, including ones they schedule, then moves the clock. */
    public void runUntil(long time) {
        while (!queue.isEmpty() && queue.peek().time() <= time) {
            Event next = queue.poll();
            clock.advanceTo(next.time());
            next.action().run();
        }
        clock.advanceTo(time);
    }

    /** Returns how many actions are waiting. */
    public int pending() {
        return queue.size();
    }
}
