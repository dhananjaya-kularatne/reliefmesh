package io.reliefmesh.hub;

import static io.reliefmesh.hub.core.TestRecords.NIMALI;
import static io.reliefmesh.hub.core.TestRecords.at;
import static io.reliefmesh.hub.core.TestRecords.id;
import static io.reliefmesh.hub.core.TestRecords.rescue;
import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.InMemoryPeerCursors;
import io.reliefmesh.hub.core.PeerSync;
import io.reliefmesh.hub.core.Storage;
import io.reliefmesh.sync.SyncLimits;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** This hub, on PostgreSQL, removing tombstones on the hub thread. */
@HubIntegrationTest
class TombstoneCleanupTest {

    private static final long AFTER_THE_HORIZON =
            System.currentTimeMillis() + SyncLimits.TOMBSTONE_HORIZON.toMinutes() * 60_000 + 60_000;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private Storage storage;

    @Autowired
    private HubThread hubThread;

    // Its own, so what other tests taught the hub's PeerSync about neighbours does not leak in.
    private PeerSync sync;

    @BeforeEach
    void storeARecordWithATombstone() {
        jdbc.sql("TRUNCATE record_fields, records").update();
        sync = new PeerSync(ReplicaId.of(HubIntegrationTest.HUB_ID), storage, new InMemoryPeerCursors());
        storage.merge(List.of(rescue(1), rescue(1).clearDelta("people", at(2_000, NIMALI))));
    }

    private TombstoneCleanup cleanup(List<String> region, long now) {
        return new TombstoneCleanup(new HubProperties(HubIntegrationTest.HUB_ID, null, null, region), sync, storage,
                hubThread, () -> now);
    }

    private boolean hasTombstone() {
        return storage.get(id(1)).orElseThrow().fields().fields().containsKey("people");
    }

    @Test
    void removesTombstonesFromRecordsUnchangedForTheHorizon() {
        assertThat(cleanup(List.of(HubIntegrationTest.HUB_ID), AFTER_THE_HORIZON).cleanUp()).isEqualTo(1);

        assertThat(hasTombstone()).isFalse();
        assertThat(storage.lastPosition()).isEqualTo(1);
    }

    @Test
    void keepsTombstonesInsideTheHorizon() {
        assertThat(cleanup(List.of(HubIntegrationTest.HUB_ID), System.currentTimeMillis()).cleanUp()).isZero();

        assertThat(hasTombstone()).isTrue();
    }

    @Test
    void waitsForEveryOtherHubInTheRegion() {
        assertThat(cleanup(List.of(HubIntegrationTest.HUB_ID, "hub-gampaha"), AFTER_THE_HORIZON).cleanUp()).isZero();

        assertThat(hasTombstone()).isTrue();
    }

    @Test
    void removesNothingWithoutARegion() {
        TombstoneCleanup off = cleanup(null, AFTER_THE_HORIZON);
        off.start();

        assertThat(off.isRunning()).isFalse();
        assertThat(off.cleanUp()).isZero();
        assertThat(hasTombstone()).isTrue();
    }
}
