package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SchedulerTest {

    private final Scheduler scheduler = new Scheduler(new SimulatedClock(1_000));
    private final List<String> ran = new ArrayList<>();

    @Test
    void runsActionsInTimeOrderAndMovesTheClock() {
        scheduler.at(1_300, () -> ran.add("third at " + now()));
        scheduler.at(1_100, () -> ran.add("first at " + now()));
        scheduler.after(200, () -> ran.add("second at " + now()));

        scheduler.runUntil(2_000);

        assertThat(ran).containsExactly("first at 1100", "second at 1200", "third at 1300");
        assertThat(now()).isEqualTo(2_000);
    }

    @Test
    void actionsDueAtTheSameTimeRunInTheOrderScheduled() {
        for (String name : List.of("a", "b", "c", "d")) {
            scheduler.at(1_500, () -> ran.add(name));
        }

        scheduler.runUntil(1_500);

        assertThat(ran).containsExactly("a", "b", "c", "d");
    }

    @Test
    void leavesLaterActionsWaiting() {
        scheduler.at(1_100, () -> ran.add("soon"));
        scheduler.at(5_000, () -> ran.add("later"));

        scheduler.runUntil(2_000);

        assertThat(ran).containsExactly("soon");
        assertThat(scheduler.pending()).isEqualTo(1);
    }

    @Test
    void runsWhatAnActionSchedulesIfItIsDueInTime() {
        scheduler.at(1_100, () -> {
            ran.add("outer");
            scheduler.after(50, () -> ran.add("inner at " + now()));
            scheduler.after(5_000, () -> ran.add("too late"));
        });

        scheduler.runUntil(2_000);

        assertThat(ran).containsExactly("outer", "inner at 1150");
    }

    @Test
    void refusesThePast() {
        scheduler.runUntil(2_000);

        assertThatIllegalArgumentException().isThrownBy(() -> scheduler.at(1_999, () -> { }));
        assertThatIllegalArgumentException().isThrownBy(() -> scheduler.runUntil(1_000));
    }

    private long now() {
        return scheduler.clock().currentTimeMillis();
    }
}
