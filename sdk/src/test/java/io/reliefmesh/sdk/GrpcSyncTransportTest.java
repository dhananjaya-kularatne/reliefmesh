package io.reliefmesh.sdk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.InMemoryStorage;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.sync.grpc.SyncProtos;
import io.reliefmesh.sync.grpc.v1.PullRequest;
import io.reliefmesh.sync.grpc.v1.PullResponse;
import io.reliefmesh.sync.grpc.v1.PushRequest;
import io.reliefmesh.sync.grpc.v1.PushResponse;
import io.reliefmesh.sync.grpc.v1.SyncServiceGrpc;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The gRPC transport against a gRPC server in the same process, with no real network. */
class GrpcSyncTransportTest {

    private static final Duration MAX_DRIFT = Duration.ofMinutes(1);

    private final AtomicLong time = new AtomicLong(1_764_547_200_000L);
    private final Hub hub = new Hub(ReplicaId.of("hub-kaduwela"), new InMemoryStorage());
    private final CountDownLatch release = new CountDownLatch(1);
    private Server server;
    private ManagedChannel channel;

    /** A small stand-in for the hub service: the real one lives in the hub module. */
    private final class HubService extends SyncServiceGrpc.SyncServiceImplBase {

        private final boolean hang;

        HubService(boolean hang) {
            this.hang = hang;
        }

        @Override
        public synchronized void push(PushRequest request, StreamObserver<PushResponse> responses) {
            awaitIfHanging();
            responses.onNext(SyncProtos.toProto(hub.push(SyncProtos.fromProto(request))));
            responses.onCompleted();
        }

        @Override
        public synchronized void pull(PullRequest request, StreamObserver<PullResponse> responses) {
            awaitIfHanging();
            responses.onNext(SyncProtos.toProto(hub.pull(SyncProtos.fromProto(request))));
            responses.onCompleted();
        }

        private void awaitIfHanging() {
            if (hang) {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    private GrpcSyncTransport start(boolean hang, Duration timeout) throws IOException {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).addService(new HubService(hang)).build().start();
        channel = InProcessChannelBuilder.forName(name).build();
        return new GrpcSyncTransport(channel, timeout);
    }

    @AfterEach
    void stop() throws InterruptedException {
        release.countDown();
        if (channel != null) {
            channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
        if (server != null) {
            server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private Device device(String id, long seed) {
        return new Device(ReplicaId.of(id), new InMemoryLocalStore(), time::get, new Random(seed), MAX_DRIFT);
    }

    @Test
    void devicesSyncThroughGrpc() throws IOException {
        GrpcSyncTransport transport = start(false, Duration.ofSeconds(5));
        Device kamal = device("phone-kamal", 1);
        Device nimali = device("phone-nimali", 2);
        RecordId id = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("location", "Kaduwela", "people", "4"));

        kamal.sync(transport);
        nimali.sync(transport);

        assertThat(nimali.get(id)).isEqualTo(kamal.get(id));
        assertThat(kamal.pendingChanges()).isZero();
    }

    @Test
    void aHubThatDoesNotAnswerInTimeFailsTheSync() throws IOException {
        GrpcSyncTransport transport = start(true, Duration.ofMillis(200));
        Device kamal = device("phone-kamal", 1);
        kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));

        assertThatThrownBy(() -> kamal.sync(transport))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.DEADLINE_EXCEEDED));
        assertThat(kamal.pendingChanges()).isEqualTo(1);
    }

    @Test
    void rejectsATimeoutThatIsNotPositive() throws IOException {
        start(false, Duration.ofSeconds(5));

        assertThatThrownBy(() -> new GrpcSyncTransport(channel, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
