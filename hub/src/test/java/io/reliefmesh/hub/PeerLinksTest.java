package io.reliefmesh.hub;

import static io.reliefmesh.hub.core.TestRecords.rescue;
import static io.reliefmesh.hub.core.TestRecords.supply;
import static org.assertj.core.api.Assertions.assertThat;

import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.HubProperties.Peer;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.InMemoryPeerCursors;
import io.reliefmesh.hub.core.InMemoryStorage;
import io.reliefmesh.hub.core.PeerCursors;
import io.reliefmesh.hub.core.PeerSync;
import io.reliefmesh.hub.core.Storage;
import io.reliefmesh.hub.core.TestRecords;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.HubKnowledge;
import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** This hub, on PostgreSQL, pulling over gRPC from a neighbour hub running in the test. */
@HubIntegrationTest
class PeerLinksTest {

    private static final ReplicaId GAMPAHA = ReplicaId.of("hub-gampaha");

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private Storage storage;

    @Autowired
    private PeerCursors cursors;

    @Autowired
    private PeerSync sync;

    @Autowired
    private HubThread hubThread;

    private final InMemoryStorage gampahaStorage = new InMemoryStorage();
    private final PeerSync gampahaPeers = new PeerSync(GAMPAHA, gampahaStorage, new InMemoryPeerCursors());
    private Server gampaha;
    private PeerLinks links;

    @BeforeEach
    void startTheNeighbour() throws IOException {
        jdbc.sql("TRUNCATE record_fields, records, peer_cursors").update();
        gampaha = ServerBuilder.forPort(0)
                .addService(new SyncGrpcService(new Hub(GAMPAHA, gampahaStorage), gampahaPeers))
                .build()
                .start();
    }

    @AfterEach
    void stop() throws InterruptedException {
        if (links != null) {
            links.stop();
        }
        gampaha.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    private PeerLinks linksTo(Duration interval, Peer... peers) {
        HubProperties properties = new HubProperties(HubIntegrationTest.HUB_ID, List.of(peers), interval, null);
        links = new PeerLinks(properties, sync, hubThread);
        return links;
    }

    private Peer gampahaPeer() {
        return new Peer(GAMPAHA.value(), "localhost:" + gampaha.getPort());
    }

    @Test
    void recordsAtANeighbourReachThisHubsDatabase() {
        gampahaStorage.merge(List.of(rescue(1), supply(2)));
        PeerLinks links = linksTo(Duration.ofMinutes(1), gampahaPeer());

        assertThat(links.syncWithPeers()).isEqualTo(2);

        assertThat(storage.get(rescue(1).id())).contains(rescue(1));
        assertThat(cursors.get(GAMPAHA)).contains(new Cursor(GAMPAHA, 2));
        assertThat(links.syncWithPeers()).isZero();
    }

    @Test
    void afterCatchingUpThisHubKnowsWhatTheNeighbourHeld() {
        gampahaStorage.merge(List.of(rescue(1), supply(2)));
        PeerLinks links = linksTo(Duration.ofMinutes(1), gampahaPeer());

        links.syncWithPeers();

        ReplicaId self = ReplicaId.of(HubIntegrationTest.HUB_ID);
        HubKnowledge knowledge = sync.knowledge();
        assertThat(knowledge.position(self, GAMPAHA)).isEqualTo(2);
        assertThat(knowledge.position(GAMPAHA, GAMPAHA)).isEqualTo(2);
        // Gampaha has not pulled from this hub, so this hub's records are not held everywhere.
        storage.merge(List.of(TestRecords.rescue(3)));
        assertThat(sync.heldEverywhere(Set.of(self, GAMPAHA))).isZero();
    }

    @Test
    void aNeighbourThatIsDownDoesNotStopTheOthers() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        gampahaStorage.merge(List.of(rescue(1)));
        PeerLinks links = linksTo(Duration.ofMinutes(1), new Peer("hub-kandy", "localhost:" + closedPort),
                gampahaPeer());

        assertThat(links.syncWithPeers()).isEqualTo(1);
        assertThat(cursors.get(ReplicaId.of("hub-kandy"))).isEmpty();
    }

    @Test
    void pullsOnAScheduleOnceStarted() throws InterruptedException {
        PeerLinks links = linksTo(Duration.ofMillis(100), gampahaPeer());
        links.start();
        assertThat(links.isRunning()).isTrue();

        gampahaStorage.merge(List.of(rescue(1)));

        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (storage.get(rescue(1).id()).isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }
        assertThat(storage.get(rescue(1).id())).contains(rescue(1));
        links.stop();
        assertThat(links.isRunning()).isFalse();
    }
}
