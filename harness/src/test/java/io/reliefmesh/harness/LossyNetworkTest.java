package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The real hub and phone code over a network that loses requests and answers and repeats them. */
class LossyNetworkTest {

    @Test
    void everyPhoneAndHubAgreeOnceALossyNetworkHeals() {
        AtomicInteger failures = new AtomicInteger();
        AtomicInteger copies = new AtomicInteger();
        Randomized.check(100, random -> {
            Districts districts = new Districts(random, random.nextInt(1, 4), random.nextInt(1, 5));
            districts.network.conditions(Districts.randomConditions(random, 0.4));
            int minutes = random.nextInt(1, 90);
            for (int minute = 0; minute < minutes; minute++) {
                districts.step();
            }
            districts.settle();

            districts.assertConverged();
            List<String> trace = districts.network.trace();
            failures.addAndGet((int) trace.stream().filter(line -> line.endsWith("lost")).count());
            copies.addAndGet((int) trace.stream().filter(line -> line.endsWith("copy delivered")).count());
        });
        assertThat(failures).as("calls lost").hasPositiveValue();
        assertThat(copies).as("late copies delivered").hasPositiveValue();
    }

    @Test
    void aSeedAlwaysGivesTheSameRun() {
        Run first = run(42);
        Run again = run(42);
        Run other = run(43);

        assertThat(again.trace()).isEqualTo(first.trace());
        assertThat(again.records()).isEqualTo(first.records());
        assertThat(other.trace()).isNotEqualTo(first.trace());
    }

    private record Run(List<String> trace, List<?> records) {
    }

    private static Run run(long seed) {
        Random random = new Random(seed);
        Districts districts = new Districts(random, 3, 3);
        districts.network.conditions(Districts.randomConditions(random, 0.4));
        for (int minute = 0; minute < 60; minute++) {
            districts.step();
        }
        districts.settle();
        return new Run(districts.network.trace(), districts.hubs.getFirst().records());
    }
}
