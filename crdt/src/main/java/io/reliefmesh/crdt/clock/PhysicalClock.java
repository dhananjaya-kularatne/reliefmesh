package io.reliefmesh.crdt.clock;

/** The source of real time, behind an interface so tests can control it. */
@FunctionalInterface
public interface PhysicalClock {

    /** Returns the current time in milliseconds since the epoch. */
    long currentTimeMillis();

    /** Returns a clock backed by the operating system's clock. */
    static PhysicalClock system() {
        return System::currentTimeMillis;
    }
}
