package io.reliefmesh.hub;

import static org.assertj.core.api.Assertions.assertThat;

import io.grpc.Codec;
import io.grpc.DecompressorRegistry;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.sdk.Device;
import io.reliefmesh.sdk.GrpcSyncTransport;
import io.reliefmesh.sdk.InMemoryLocalStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Measures the bytes a sync puts on the network, with gzip in both directions. */
@HubIntegrationTest
class CompressionTest {

    private static final String[] PLACES = {"Kaduwela", "Kelaniya", "Biyagama", "Kolonnawa", "Wellampitiya"};
    private static final String[] ITEMS = {"water", "rice", "dry rations", "blankets", "medicine"};

    @Autowired
    private GrpcServerPort port;

    @Autowired
    private JdbcClient jdbc;

    private final List<ManagedChannel> channels = new ArrayList<>();
    private final AtomicLong time = new AtomicLong(1_764_547_200_000L);

    @BeforeEach
    void emptyTheDatabase() {
        jdbc.sql("TRUNCATE record_fields, records").update();
    }

    @AfterEach
    void disconnect() throws InterruptedException {
        for (ManagedChannel channel : channels) {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private GrpcSyncTransport connect(WireMeter meter) {
        ManagedChannel channel = ManagedChannelBuilder.forAddress("localhost", port.port())
                .usePlaintext()
                .intercept(meter)
                .build();
        channels.add(channel);
        return new GrpcSyncTransport(channel, Duration.ofSeconds(10));
    }

    private Device device(String id, long seed) {
        return new Device(ReplicaId.of(id), new InMemoryLocalStore(), time::get, new Random(seed), Duration.ofMinutes(1));
    }

    @Test
    void aSyncSendsLessThanHalfTheBytesBothWays() {
        Device kamal = device("phone-kamal", 1);
        Random random = new Random(7);
        for (int i = 0; i < 1_000; i++) {
            kamal.create(RecordKind.SUPPLY_NEED, Map.of(
                    "location", PLACES[random.nextInt(PLACES.length)],
                    "item", ITEMS[random.nextInt(ITEMS.length)],
                    "quantity", Integer.toString(random.nextInt(500)),
                    "status", "open"));
            time.addAndGet(random.nextInt(5_000));
        }
        WireMeter kamals = new WireMeter();
        kamal.sync(connect(kamals));

        WireMeter nimalis = new WireMeter();
        device("phone-nimali", 2).sync(connect(nimalis));

        assertThat(kamals.sentOnWire.get()).isLessThan(kamals.sent.get() / 2);
        assertThat(nimalis.receivedOnWire.get()).isLessThan(nimalis.received.get() / 2);
    }

    @Test
    void aDeviceThatCannotReadGzipStillGetsAnswers() {
        WireMeter meter = new WireMeter();
        ManagedChannel channel = ManagedChannelBuilder.forAddress("localhost", port.port())
                .usePlaintext()
                // Reads only uncompressed messages, like a device built without gzip.
                .decompressorRegistry(DecompressorRegistry.emptyInstance().with(Codec.Identity.NONE, false))
                .intercept(meter)
                .build();
        channels.add(channel);
        Device kamal = device("phone-kamal", 1);
        kamal.create(RecordKind.RESCUE_REQUEST, Map.of("location", "Kaduwela", "people", "4"));
        kamal.sync(new GrpcSyncTransport(channel, Duration.ofSeconds(10)));

        Device nimali = device("phone-nimali", 2);
        nimali.sync(new GrpcSyncTransport(channel, Duration.ofSeconds(10)));

        assertThat(nimali.records()).isEqualTo(kamal.records());
        assertThat(meter.receivedOnWire.get()).isEqualTo(meter.received.get());
    }
}
