package io.reliefmesh.simulator;

import java.time.Duration;
import java.util.Arrays;

/** How the hub coped: every call the phones made to it, timed. Differs from run to run. */
public record Load(Duration elapsed, int calls, int failedCalls, int failedSyncs, Duration medianCall,
                   Duration slowCall, Duration slowestCall) {

    /** Summarizes how long calls took; {@code slowCall} is the time 95% of calls stayed under. */
    static Load measure(Duration elapsed, long[] callNanos, int failedCalls, int failedSyncs) {
        long[] sorted = callNanos.clone();
        Arrays.sort(sorted);
        return new Load(elapsed, sorted.length, failedCalls, failedSyncs, percentile(sorted, 0.50),
                percentile(sorted, 0.95), percentile(sorted, 1.0));
    }

    /** Returns how many calls the hub answered each second, on average. */
    public double callsPerSecond() {
        return elapsed.isZero() ? 0 : calls * 1e9 / elapsed.toNanos();
    }

    private static Duration percentile(long[] sorted, double share) {
        if (sorted.length == 0) {
            return Duration.ZERO;
        }
        int rank = (int) Math.ceil(share * sorted.length);
        return Duration.ofNanos(sorted[Math.max(rank, 1) - 1]);
    }
}
