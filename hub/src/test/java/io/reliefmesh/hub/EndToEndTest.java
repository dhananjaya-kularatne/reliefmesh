package io.reliefmesh.hub;

import static org.assertj.core.api.Assertions.assertThat;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.sdk.Device;
import io.reliefmesh.sdk.GrpcSyncTransport;
import io.reliefmesh.sdk.LocalStore;
import io.reliefmesh.sdk.SqliteLocalStore;
import io.reliefmesh.sdk.SyncResult;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The whole system as it will be used: two phones, each with its own SQLite file, syncing
 * over the network with the hub service, which stores records in PostgreSQL.
 */
@HubIntegrationTest
class EndToEndTest {

    private static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    private static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");
    private static final Duration MAX_DRIFT = Duration.ofMinutes(1);

    @Autowired
    private GrpcServerPort port;

    @Autowired
    private JdbcClient jdbc;

    @TempDir
    private Path directory;

    private ManagedChannel channel;
    private GrpcSyncTransport hub;

    @BeforeEach
    void connect() {
        jdbc.sql("TRUNCATE record_fields, records").update();
        channel = ManagedChannelBuilder.forAddress("localhost", port.port()).usePlaintext().build();
        hub = new GrpcSyncTransport(channel, Duration.ofSeconds(10));
    }

    @AfterEach
    void disconnect() throws InterruptedException {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    private LocalStore phone(ReplicaId id) {
        return SqliteLocalStore.open(directory.resolve(id + ".db"));
    }

    private static Device device(ReplicaId id, LocalStore store) {
        return new Device(id, store, PhysicalClock.system(), new SecureRandom(), MAX_DRIFT);
    }

    @Test
    void aRecordCreatedOfflineReachesAnotherPhone() {
        RecordId request;
        // Kamal has no signal. He reports a rescue request, and then his phone is switched off.
        try (LocalStore store = phone(KAMAL)) {
            request = device(KAMAL, store)
                    .create(RecordKind.RESCUE_REQUEST, Map.of("location", "Kaduwela", "people", "4"));
        }

        // Later his phone starts again, finds a signal and syncs.
        try (LocalStore kamalStore = phone(KAMAL); LocalStore nimaliStore = phone(NIMALI)) {
            Device kamal = device(KAMAL, kamalStore);
            Device nimali = device(NIMALI, nimaliStore);
            assertThat(kamal.pendingChanges()).isEqualTo(1);

            assertThat(kamal.sync(hub).pushed()).isEqualTo(1);
            SyncResult received = nimali.sync(hub);

            assertThat(received).isEqualTo(new SyncResult(0, 1));
            assertThat(nimali.get(request).orElseThrow().values())
                    .isEqualTo(Map.of("location", "Kaduwela", "people", "4"));
            assertThat(kamal.pendingChanges()).isZero();
        }
    }

    @Test
    void aChangeOnOnePhoneReachesTheOther() {
        try (LocalStore kamalStore = phone(KAMAL); LocalStore nimaliStore = phone(NIMALI)) {
            Device kamal = device(KAMAL, kamalStore);
            Device nimali = device(NIMALI, nimaliStore);
            RecordId request = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("location", "Kaduwela", "people", "4"));
            kamal.sync(hub);
            nimali.sync(hub);

            // Nimali's team reaches the people and marks the request done.
            nimali.set(request, "status", "rescued");
            nimali.sync(hub);
            kamal.sync(hub);

            assertThat(kamal.get(request).orElseThrow().get("status")).contains("rescued");
            assertThat(kamal.get(request)).isEqualTo(nimali.get(request));
        }
    }

    @Test
    void aPhoneOfflineForLongCatchesUpInPages() {
        try (LocalStore kamalStore = phone(KAMAL); LocalStore nimaliStore = phone(NIMALI)) {
            Device kamal = device(KAMAL, kamalStore);
            Device nimali = device(NIMALI, nimaliStore);
            for (int i = 0; i < 1_500; i++) {
                kamal.create(RecordKind.SUPPLY_NEED, Map.of("item", "water", "quantity", Integer.toString(i)));
            }
            kamal.sync(hub);

            SyncResult received = nimali.sync(hub);

            assertThat(received.pulled()).isEqualTo(1_500);
            assertThat(nimali.records()).isEqualTo(kamal.records());
        }
    }
}
