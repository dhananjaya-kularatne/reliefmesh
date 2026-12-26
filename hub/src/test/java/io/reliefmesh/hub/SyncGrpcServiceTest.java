package io.reliefmesh.hub;

import static io.reliefmesh.hub.core.TestRecords.rescue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.TestRecords;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.HubKnowledge;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.grpc.SyncProtos;
import io.reliefmesh.sync.grpc.v1.KnowledgeRequest;
import io.reliefmesh.sync.grpc.v1.SyncServiceGrpc;
import io.reliefmesh.sync.grpc.v1.SyncServiceGrpc.SyncServiceBlockingStub;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Devices syncing with the hub over the network, the way real devices will. */
@HubIntegrationTest
class SyncGrpcServiceTest {

    @Autowired
    private GrpcServerPort port;

    @Autowired
    private JdbcClient jdbc;

    private final List<ManagedChannel> channels = new ArrayList<>();

    @BeforeEach
    void emptyTheDatabase() {
        jdbc.sql("TRUNCATE record_fields, records").update();
    }

    @AfterEach
    void closeConnections() {
        channels.forEach(ManagedChannel::shutdownNow);
    }

    /** Connects a new device to the hub. */
    private SyncServiceBlockingStub device() {
        ManagedChannel channel = ManagedChannelBuilder.forAddress("localhost", port.port()).usePlaintext().build();
        channels.add(channel);
        return SyncServiceGrpc.newBlockingStub(channel);
    }

    private static void push(SyncServiceBlockingStub device, ReliefRecord... changes) {
        device.push(SyncProtos.toProto(new PushRequest(List.of(changes))));
    }

    private static PullResponse pull(SyncServiceBlockingStub device, Optional<Cursor> after, int limit) {
        PullRequest request = after.map(cursor -> PullRequest.after(cursor, limit))
                .orElseGet(() -> PullRequest.first(limit));
        return SyncProtos.fromProto(device.pull(SyncProtos.toProto(request)));
    }

    @Test
    void aRecordPushedByOneDeviceReachesAnother() {
        SyncServiceBlockingStub kamal = device();
        SyncServiceBlockingStub nimali = device();

        push(kamal, rescue(1));
        PullResponse received = pull(nimali, Optional.empty(), 100);

        assertThat(received.records()).containsExactly(rescue(1));
        assertThat(received.cursor().hub().value()).isEqualTo(HubIntegrationTest.HUB_ID);
    }

    @Test
    void thePushResponseCountsTheChanges() {
        var response = device().push(SyncProtos.toProto(new PushRequest(List.of(rescue(1), rescue(2)))));

        assertThat(response.getAccepted()).isEqualTo(2);
    }

    @Test
    void aLongListComesInPages() {
        SyncServiceBlockingStub device = device();
        push(device, rescue(1), rescue(2), rescue(3));

        PullResponse first = pull(device, Optional.empty(), 2);
        PullResponse second = pull(device, Optional.of(first.cursor()), 2);

        assertThat(first.records()).hasSize(2);
        assertThat(first.hasMore()).isTrue();
        assertThat(second.records()).containsExactly(rescue(3));
        assertThat(second.hasMore()).isFalse();
    }

    @Test
    void aMalformedRecordIsRejectedAsAnInvalidArgument() {
        var malformed = SyncProtos.toProto(rescue(1)).toBuilder()
                .setKind(io.reliefmesh.sync.grpc.v1.RecordKind.RECORD_KIND_UNSPECIFIED)
                .build();
        var request = io.reliefmesh.sync.grpc.v1.PushRequest.newBuilder().addChanges(malformed).build();

        assertThatThrownBy(() -> device().push(request))
                .isInstanceOfSatisfying(StatusRuntimeException.class, error -> {
                    assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
                    assertThat(error.getStatus().getDescription()).contains("no known kind");
                });
    }

    @Test
    void aPushThatCannotBeMergedIsRejectedAndStoresNothing() {
        SyncServiceBlockingStub device = device();
        push(device, rescue(1));
        ReliefRecord wrongKind = ReliefRecord.empty(TestRecords.id(1), RecordKind.SUPPLY_NEED);

        assertThatThrownBy(() -> push(device, rescue(2), wrongKind))
                .isInstanceOfSatisfying(StatusRuntimeException.class, error ->
                        assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));

        assertThat(pull(device, Optional.empty(), 100).records()).containsExactly(rescue(1));
    }

    /**
     * Many devices push at once. Every record is stored and positions run 1, 2, 3 with no gap or
     * clash.
     */
    @Test
    void manyDevicesPushingAtOnceAreAllStored() throws Exception {
        int devices = 8;
        int pushesEach = 25;
        ExecutorService threads = Executors.newFixedThreadPool(devices);
        try {
            List<Future<?>> done = new ArrayList<>();
            for (int d = 0; d < devices; d++) {
                SyncServiceBlockingStub device = device();
                int first = d * pushesEach;
                done.add(threads.submit(() -> {
                    for (int i = first; i < first + pushesEach; i++) {
                        push(device, rescue(i));
                    }
                }));
            }
            for (Future<?> future : done) {
                future.get();
            }
        } finally {
            threads.shutdownNow();
        }

        SyncServiceBlockingStub reader = device();
        Set<ReliefRecord> received = new HashSet<>();
        PullResponse response = pull(reader, Optional.empty(), 1_000);
        received.addAll(response.records());

        assertThat(received).hasSize(devices * pushesEach);
        assertThat(response.cursor().position()).isEqualTo(devices * pushesEach);
    }

    @Test
    void tellsANeighbourHubWhatItHolds() {
        SyncServiceBlockingStub neighbour = device();
        push(neighbour, TestRecords.rescue(1), TestRecords.supply(2));

        HubKnowledge knowledge = SyncProtos.fromProto(neighbour.knowledge(KnowledgeRequest.getDefaultInstance()));

        ReplicaId self = ReplicaId.of(HubIntegrationTest.HUB_ID);
        assertThat(knowledge.hub()).isEqualTo(self);
        assertThat(knowledge.position(self, self)).isEqualTo(2);
    }
}
