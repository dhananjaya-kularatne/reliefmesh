package io.reliefmesh.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class LoadTest {

    private static long[] millis(long... values) {
        return LongStream.of(values).map(value -> Duration.ofMillis(value).toNanos()).toArray();
    }

    @Test
    void summarizesHowLongCallsTook() {
        long[] calls = millis(LongStream.rangeClosed(1, 100).map(i -> 101 - i).toArray());

        Load load = Load.measure(Duration.ofSeconds(4), calls, 2, 1);

        assertThat(load.calls()).isEqualTo(100);
        assertThat(load.medianCall()).isEqualTo(Duration.ofMillis(50));
        assertThat(load.slowCall()).isEqualTo(Duration.ofMillis(95));
        assertThat(load.slowestCall()).isEqualTo(Duration.ofMillis(100));
        assertThat(load.callsPerSecond()).isEqualTo(25.0);
        assertThat(load.failedCalls()).isEqualTo(2);
        assertThat(load.failedSyncs()).isEqualTo(1);
    }

    @Test
    void oneCallIsItsOwnMedianAndSlowest() {
        Load load = Load.measure(Duration.ofSeconds(1), millis(7), 0, 0);

        assertThat(load.medianCall()).isEqualTo(Duration.ofMillis(7));
        assertThat(load.slowestCall()).isEqualTo(Duration.ofMillis(7));
    }

    @Test
    void aRunWithoutCallsHasNoTimes() {
        Load load = Load.measure(Duration.ZERO, new long[0], 0, 0);

        assertThat(load.medianCall()).isZero();
        assertThat(load.slowestCall()).isZero();
        assertThat(load.callsPerSecond()).isZero();
    }
}
