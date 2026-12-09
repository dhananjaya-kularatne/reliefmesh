package io.reliefmesh.hub;

import static io.reliefmesh.hub.core.TestRecords.KAMAL;
import static io.reliefmesh.hub.core.TestRecords.NIMALI;
import static io.reliefmesh.hub.core.TestRecords.at;
import static io.reliefmesh.hub.core.TestRecords.rescue;
import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The hub as the service runs it: configured by Spring and storing records in PostgreSQL. */
@HubIntegrationTest
class HubOnPostgresTest {

    @Autowired
    private Hub hub;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void emptyTheDatabase() {
        jdbc.sql("TRUNCATE record_fields, records").update();
    }

    @Test
    void usesTheConfiguredId() {
        assertThat(hub.id()).isEqualTo(ReplicaId.of(HubIntegrationTest.HUB_ID));
    }

    @Test
    void aRecordPushedByOneDeviceReachesAnother() {
        ReliefRecord created = rescue(1);
        hub.push(new PushRequest(List.of(created)));

        PullResponse response = hub.pull(PullRequest.first(100));

        assertThat(response.records()).containsExactly(created);
        assertThat(response.cursor()).isEqualTo(new Cursor(hub.id(), 1));
    }

    @Test
    void changesFromTwoDevicesAreMergedInTheDatabase() {
        ReliefRecord shared = rescue(1);
        hub.push(new PushRequest(List.of(shared)));

        hub.push(new PushRequest(List.of(shared.setDelta("people", "6", at(2_000, KAMAL)))));
        hub.push(new PushRequest(List.of(
                shared.setDelta("situation", "roof", at(2_000, NIMALI)),
                shared.clearDelta("location", at(2_000, NIMALI)))));

        ReliefRecord stored = hub.pull(PullRequest.first(100)).records().getFirst();
        assertThat(stored.get("people")).contains("6");
        assertThat(stored.get("situation")).contains("roof");
        assertThat(stored.get("location")).isEmpty();
    }

    @Test
    void aClearedFieldStaysClearedWhenAnOlderWriteArrives() {
        ReliefRecord shared = rescue(1);
        hub.push(new PushRequest(List.of(shared, shared.clearDelta("location", at(3_000, NIMALI)))));

        hub.push(new PushRequest(List.of(shared.setDelta("location", "Malabe", at(2_000, KAMAL)))));

        assertThat(hub.pull(PullRequest.first(100)).records().getFirst().get("location")).isEmpty();
    }
}
