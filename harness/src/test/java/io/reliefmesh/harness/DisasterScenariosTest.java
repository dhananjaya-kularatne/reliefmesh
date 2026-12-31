package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.harness.Faults.Chances;
import io.reliefmesh.harness.Network.Conditions;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Whole disaster stories, each run with many seeds. Every minute is checked, and once the faults
 * are repaired every hub and phone must agree. Set the seeds with -Dreliefmesh.scenario.cases=n.
 */
class DisasterScenariosTest {

    static final int CASES = Integer.getInteger("reliefmesh.scenario.cases", 10);
    private static final Duration HOUR = Duration.ofHours(1);

    @Test
    void aFloodCutsOneDistrictOffForHalfADay() {
        story(3, 3, districts -> {
            districts.network.conditions(Districts.randomConditions(districts.random, 0.2));
            districts.run(HOUR);
            int cut = districts.random.nextInt(districts.hubs.size());
            districts.network.split(districts.district(cut));
            districts.run(Duration.ofHours(12));
            districts.network.heal();
            districts.run(HOUR);
        });
    }

    @Test
    void theMiddleHubGoesDownDuringTheRush() {
        story(3, 4, districts -> {
            districts.network.conditions(Districts.randomConditions(districts.random, 0.1));
            districts.run(Duration.ofMinutes(30));
            HubNode middle = districts.hubs.get(1);
            middle.crash();
            districts.run(Duration.ofHours(3));

            int waiting = districts.phones.get(1).stream().mapToInt(phone -> phone.device().pendingChanges()).sum();
            assertThat(waiting).as("phones kept recording while their hub was down").isPositive();
            middle.restart();
            districts.run(HOUR);
        });
    }

    @Test
    void phonesWithClocksDaysWrongStillAgree() {
        story(2, 4, districts -> {
            Random random = districts.random;
            districts.network.conditions(Districts.randomConditions(random, 0.2));
            for (PhoneNode phone : districts.allPhones()) {
                phone.clock().shift(random.nextLong(-Duration.ofDays(3).toMillis(), Duration.ofDays(3).toMillis()));
            }
            for (HubNode hub : districts.hubs) {
                hub.clock().shift(random.nextLong(-HOUR.toMillis(), HOUR.toMillis()));
            }
            districts.run(Duration.ofHours(3));
        });
    }

    @Test
    void weakLinksAllDay() {
        story(3, 2, districts -> {
            districts.network.conditions(new Conditions(0.5, 0.3, 0.3, Duration.ofMinutes(30)));
            districts.run(Duration.ofHours(8));
        });
    }

    @Test
    void everythingGoesWrongForADay() {
        story(3, 2, districts -> {
            districts.network.conditions(Districts.randomConditions(districts.random, 0.4));
            districts.withFaults(new Chances(0.05, 0.2, 0.05, 0.05, 0.1, Duration.ofMinutes(30)));
            districts.run(Duration.ofHours(24));
        });
    }

    @Test
    void everyoneEditsTheSameRecordFromBothSidesOfASplit() {
        story(2, 3, districts -> {
            PhoneNode first = districts.phones.getFirst().getFirst();
            RecordId shelter = first.device().create(RecordKind.SHELTER_STATUS, Map.of("name", "school"));
            districts.settle();
            districts.network.split(districts.district(0));
            for (int minute = 0; minute < 120; minute++) {
                districts.step();
                for (PhoneNode phone : districts.allPhones()) {
                    if (districts.random.nextBoolean()) {
                        String field = districts.randomField(RecordKind.SHELTER_STATUS);
                        phone.device().set(shelter, field,
                                districts.randomValue(RecordKind.SHELTER_STATUS, field));
                    }
                }
            }
            districts.network.heal();
        });
    }

    // Builds the districts, plays the story, repairs everything and checks all agree.
    private static void story(int hubs, int phonesEach, Consumer<Districts> plot) {
        Randomized.check(CASES, random -> {
            Districts districts = new Districts(random, hubs, phonesEach);
            try {
                plot.accept(districts);
                districts.settle();
                districts.assertConverged();
            } catch (AssertionError | RuntimeException failure) {
                List<String> trace = districts.network.trace();
                String last = String.join("\n", trace.subList(Math.max(0, trace.size() - 30), trace.size()));
                throw new AssertionError(failure.getMessage() + "\nlast network events:\n" + last, failure);
            }
        });
    }
}
