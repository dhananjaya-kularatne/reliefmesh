package io.reliefmesh.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.sdk.SyncTransport;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class SimulationTest {

    @Test
    void aDistrictOfPhonesEndsWithTheHubsRecords() {
        Outcome report = Simulation.run(Scenario.district(50, 120, 42)).outcome();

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

        assertThat(Simulation.run(scenario).outcome()).isEqualTo(Simulation.run(scenario).outcome());
    }

    @Test
    void anyScenarioConverges() {
        Randomized.check(100, random -> {
            Scenario scenario = new Scenario(random.nextInt(1, 8), random.nextInt(1, 40),
                    random.nextDouble(), random.nextDouble(), random.nextDouble(), random.nextLong());

            Outcome report = Simulation.run(scenario).outcome();

            assertThat(report.converged()).as("%s", scenario).isTrue();
            assertThat(report.recordsAtHub()).isEqualTo(report.recordsCreated());
        });
    }

    @Test
    void phonesThatNeverHaveSignalCatchUpWhenTheNetworkReturns() {
        Outcome report = Simulation.run(new Scenario(10, 60, 1, 0, 0.2, 3)).outcome();

        assertThat(report.signalShare()).isZero();
        assertThat(report.converged()).isTrue();
        assertThat(report.recordsAtHub()).isEqualTo(report.recordsCreated());
    }

    @Test
    @Timeout(30)
    void aHubThatGoesDownMidRoundIsReportedWithoutLeavingPhonesWaiting() {
        AtomicInteger pushes = new AtomicInteger();
        SyncTransport failing = new SyncTransport() {
            @Override
            public PushResponse push(PushRequest request) {
                // Half the phones get through, then the hub goes down.
                if (pushes.incrementAndGet() > 10) {
                    throw new IllegalStateException("no route to the hub");
                }
                return new PushResponse(request.changes().size());
            }

            @Override
            public PullResponse pull(PullRequest request) {
                return new PullResponse(List.of(), new Cursor(ReplicaId.of("hub"), 0), false);
            }
        };

        Report report = Simulation.run(new Scenario(20, 5, 0, 0, 1, 5), failing);

        assertThat(report.outcome().converged()).isFalse();
        assertThat(report.load().failedSyncs()).isPositive();
        assertThat(report.load().failedCalls()).isPositive().isLessThan(report.load().calls());
    }
}
