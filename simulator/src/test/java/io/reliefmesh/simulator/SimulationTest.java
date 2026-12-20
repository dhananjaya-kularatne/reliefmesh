package io.reliefmesh.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import org.junit.jupiter.api.Test;

class SimulationTest {

    @Test
    void aDistrictOfPhonesEndsWithTheHubsRecords() {
        Report report = Simulation.run(Scenario.district(50, 120, 42));

        assertThat(report.converged()).isTrue();
        assertThat(report.recordsCreated()).isPositive();
        assertThat(report.recordsAtHub()).isEqualTo(report.recordsCreated());
        assertThat(report.changes()).isGreaterThan(report.recordsCreated());
        assertThat(report.largestOutbox()).isGreaterThan(1);
        assertThat(report.signalShare()).isBetween(0.2, 0.8);
    }

    @Test
    void theSameSeedReplaysTheSameRun() {
        Scenario scenario = Scenario.district(20, 60, 7);

        assertThat(Simulation.run(scenario)).isEqualTo(Simulation.run(scenario));
    }

    @Test
    void anyScenarioConverges() {
        Randomized.check(100, random -> {
            Scenario scenario = new Scenario(random.nextInt(1, 8), random.nextInt(1, 40),
                    random.nextDouble(), random.nextDouble(), random.nextDouble(), random.nextLong());

            Report report = Simulation.run(scenario);

            assertThat(report.converged()).as("%s", scenario).isTrue();
            assertThat(report.recordsAtHub()).isEqualTo(report.recordsCreated());
        });
    }

    @Test
    void phonesThatNeverHaveSignalCatchUpWhenTheNetworkReturns() {
        Report report = Simulation.run(new Scenario(10, 60, 1, 0, 0.2, 3));

        assertThat(report.signalShare()).isZero();
        assertThat(report.converged()).isTrue();
        assertThat(report.recordsAtHub()).isEqualTo(report.recordsCreated());
    }
}
