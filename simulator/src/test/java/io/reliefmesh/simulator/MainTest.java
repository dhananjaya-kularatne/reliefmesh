package io.reliefmesh.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.reliefmesh.simulator.Main.Command;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MainTest {

    @Test
    void readsTheOptions() {
        Command command = Command.parse("--phones", "500", "--hub", "localhost:9090", "--seed", "7");

        assertThat(command.region()).isEqualTo(Region.line(1, Scenario.district(500, 120, 7)));
        assertThat(command.hub()).contains("localhost:9090");
    }

    @Test
    void withoutOptionsRunsAThousandPhonesForTwoHoursInMemory() {
        Command command = Command.parse();

        assertThat(command.region()).isEqualTo(Region.line(1, Scenario.district(1_000, 120, 1)));
        assertThat(command.hub()).isEqualTo(Optional.empty());
    }

    @Test
    void readsHowManyDistricts() {
        Command command = Command.parse("--districts", "3", "--phones", "200");

        assertThat(command.region()).isEqualTo(Region.line(3, Scenario.district(200, 120, 1)));
    }

    @Test
    void rejectsWhatItDoesNotUnderstand() {
        assertThatIllegalArgumentException().isThrownBy(() -> Command.parse("--phone", "5"))
                .withMessage("unknown option: --phone");
        assertThatIllegalArgumentException().isThrownBy(() -> Command.parse("--phones"))
                .withMessage("--phones needs a value");
        assertThatIllegalArgumentException().isThrownBy(() -> Command.parse("--minutes", "two"))
                .withMessage("--minutes must be a whole number: two");
        assertThatIllegalArgumentException().isThrownBy(() -> Command.parse("--phones", "0"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Command.parse("--districts", "2", "--hub", "localhost:9090"))
                .withMessage("--hub runs one district; leave out --districts");
    }

    @Test
    void describesTheReport() {
        Outcome outcome = new Outcome(1, 1_000, 120, 3_812, 11_920, 25_031, 3_812, 11, 0.35, 0, true);
        Load load = new Load(Duration.ofSeconds(4), 8_000, 0, 0, Duration.ofMillis(2), Duration.ofMillis(9),
                Duration.ofMillis(120));

        String text = Main.describe(new Report(outcome, load), "a hub in memory");

        assertThat(text)
                .contains("1,000 phones, 120 simulated minutes, against a hub in memory")
                .contains("Records created      3,812")
                .contains("Every phone matches the hub: yes")
                .contains("Hub calls  8,000 in 4.0 s, 2,000 a second (0 failed)")
                .contains("Call time  median 2.0 ms, 95% under 9.0 ms, slowest 120.0 ms")
                .doesNotContain("Links between hubs");
    }

    @Test
    void describesARegion() {
        Outcome outcome = new Outcome(3, 600, 120, 900, 2_700, 8_000, 900, 9, 0.35, 0.374, true);
        Load load = Load.measure(Duration.ofSeconds(2), new long[] {1_000_000}, 0, 0);

        String text = Main.describe(new Report(outcome, load), "hubs in memory");

        assertThat(text)
                .contains("3 districts of 200 phones, 120 simulated minutes, against hubs in memory")
                .contains("Links between hubs   up 37%");
    }
}
