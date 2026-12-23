package io.reliefmesh.hub;

import static org.assertj.core.api.Assertions.assertThat;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.reliefmesh.sdk.GrpcSyncTransport;
import io.reliefmesh.simulator.Outcome;
import io.reliefmesh.simulator.Report;
import io.reliefmesh.simulator.Scenario;
import io.reliefmesh.simulator.Simulation;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** A simulated district of phones syncing at the same time with the hub service on PostgreSQL. */
@HubIntegrationTest
class SimulatedDistrictTest {

    @Autowired
    private GrpcServerPort port;

    @Autowired
    private JdbcClient jdbc;

    private ManagedChannel channel;
    private GrpcSyncTransport hub;

    @BeforeEach
    void connect() {
        jdbc.sql("TRUNCATE record_fields, records").update();
        channel = ManagedChannelBuilder.forAddress("localhost", port.port()).usePlaintext().build();
        hub = new GrpcSyncTransport(channel, Duration.ofSeconds(30));
    }

    @AfterEach
    void disconnect() throws InterruptedException {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    void everyPhoneEndsWithTheHubsRecords() {
        Scenario scenario = Scenario.district(200, 60, 11);

        Report report = Simulation.run(scenario, hub);

        Outcome outcome = report.outcome();
        assertThat(outcome.converged()).isTrue();
        assertThat(outcome.recordsAtHub()).isEqualTo(outcome.recordsCreated()).isPositive();
        assertThat(report.load().failedSyncs()).isZero();
        // The real service ends exactly where the hub logic alone does.
        assertThat(outcome).isEqualTo(Simulation.run(scenario).outcome());
    }
}
