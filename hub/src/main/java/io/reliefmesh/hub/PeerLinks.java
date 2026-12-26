package io.reliefmesh.hub;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.StatusRuntimeException;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.PeerLink;
import io.reliefmesh.hub.core.PeerSync;
import io.reliefmesh.sync.HubKnowledge;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.grpc.SyncProtos;
import io.reliefmesh.sync.grpc.v1.KnowledgeRequest;
import io.reliefmesh.sync.grpc.v1.SyncServiceGrpc;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * Pulls from every neighbour hub on a schedule. Network waits happen on this class's own thread;
 * merging runs on the hub thread, so devices are never held up by a slow neighbour.
 */
final class PeerLinks implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(PeerLinks.class);
    private static final Duration CALL_TIMEOUT = Duration.ofSeconds(30);

    private final PeerSync sync;
    private final HubThread hubThread;
    private final Duration interval;
    private final List<Neighbour> neighbours = new ArrayList<>();
    private ScheduledExecutorService schedule;

    private record Neighbour(ReplicaId id, ManagedChannel channel, PeerLink link) {
    }

    PeerLinks(HubProperties properties, PeerSync sync, HubThread hubThread) {
        this.sync = Objects.requireNonNull(sync, "sync");
        this.hubThread = Objects.requireNonNull(hubThread, "hubThread");
        this.interval = properties.peerSyncInterval();
        for (HubProperties.Peer peer : properties.peers()) {
            ManagedChannel channel = ManagedChannelBuilder.forTarget(peer.address()).usePlaintext().build();
            SyncServiceGrpc.SyncServiceBlockingStub stub = SyncServiceGrpc.newBlockingStub(channel)
                    .withCompression("gzip");
            PeerLink link = new PeerLink() {
                @Override
                public PullResponse pull(PullRequest request) {
                    return SyncProtos.fromProto(withDeadline(stub).pull(SyncProtos.toProto(request)));
                }

                @Override
                public Optional<HubKnowledge> knowledge() {
                    return Optional.of(SyncProtos.fromProto(
                            withDeadline(stub).knowledge(KnowledgeRequest.getDefaultInstance())));
                }
            };
            neighbours.add(new Neighbour(ReplicaId.of(peer.id()), channel, link));
        }
    }

    private static SyncServiceGrpc.SyncServiceBlockingStub withDeadline(SyncServiceGrpc.SyncServiceBlockingStub stub) {
        return stub.withDeadlineAfter(CALL_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Catches up with every neighbour once, and returns how many records arrived. */
    int syncWithPeers() {
        int received = 0;
        for (Neighbour neighbour : neighbours) {
            try {
                received += sync.catchUp(neighbour.id(), neighbour.link(), hubThread.executor());
            } catch (StatusRuntimeException e) {
                // The link between districts is down; try again next round.
                log.warn("could not reach {}: {}", neighbour.id(), e.getStatus());
            } catch (RuntimeException e) {
                log.error("sync with {} failed", neighbour.id(), e);
            }
        }
        return received;
    }

    @Override
    public synchronized void start() {
        if (neighbours.isEmpty() || schedule != null) {
            return;
        }
        schedule = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("peer-sync").factory());
        schedule.scheduleWithFixedDelay(this::syncWithPeers, 0, interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public synchronized void stop() {
        if (schedule != null) {
            schedule.shutdownNow();
            schedule = null;
        }
        neighbours.forEach(neighbour -> neighbour.channel().shutdownNow());
    }

    @Override
    public synchronized boolean isRunning() {
        return schedule != null;
    }
}
