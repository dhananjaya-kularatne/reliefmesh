package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.harness.Faults.Chances;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Hubs and phones that crash, split apart and have clocks jump, over a lossy network. */
class FaultyDistrictsTest {

    private static Chances randomChances(Random random) {
        return new Chances(random.nextDouble(0.2), random.nextDouble(0.3), random.nextDouble(0.1),
                random.nextDouble(0.1), random.nextDouble(0.2), Duration.ofMinutes(random.nextInt(0, 11)));
    }

    @Test
    void everythingAgreesOnceTheFaultsAreRepaired() {
        AtomicInteger crashes = new AtomicInteger();
        AtomicInteger splits = new AtomicInteger();
        AtomicInteger jumps = new AtomicInteger();
        Randomized.check(100, random -> {
            Districts districts = new Districts(random, random.nextInt(1, 4), random.nextInt(1, 5));
            districts.network.conditions(Districts.randomConditions(random, 0.3));
            districts.withFaults(randomChances(random));
            int minutes = random.nextInt(1, 120);
            for (int minute = 0; minute < minutes; minute++) {
                districts.step();
            }
            districts.settle();

            districts.assertConverged();
            assertThat(districts.checker.checks()).as("steps checked").isEqualTo(minutes + 1);
            List<String> trace = districts.network.trace();
            crashes.addAndGet((int) trace.stream().filter(line -> line.endsWith(" down")).count());
            splits.addAndGet((int) trace.stream().filter(line -> line.contains("split off")).count());
            jumps.addAndGet((int) trace.stream().filter(line -> line.contains("clock of")).count());
        });
        assertThat(crashes).as("crashes").hasPositiveValue();
        assertThat(splits).as("splits").hasPositiveValue();
        assertThat(jumps).as("clock jumps").hasPositiveValue();
    }

    @Test
    void aSeedAlwaysGivesTheSameFaults() {
        assertThat(trace(9)).isEqualTo(trace(9)).isNotEqualTo(trace(10));
    }

    private static List<String> trace(long seed) {
        Random random = new Random(seed);
        Districts districts = new Districts(random, 3, 3);
        districts.network.conditions(Districts.randomConditions(random, 0.3));
        districts.withFaults(new Chances(0.1, 0.2, 0.05, 0.1, 0.1, Duration.ofMinutes(5)));
        for (int minute = 0; minute < 90; minute++) {
            districts.step();
        }
        districts.settle();
        districts.assertConverged();
        return districts.network.trace();
    }
}
