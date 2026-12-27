package io.reliefmesh.harness;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.InMemoryPeerCursors;
import io.reliefmesh.hub.core.InMemoryStorage;
import io.reliefmesh.hub.core.PeerLink;
import io.reliefmesh.hub.core.PeerSync;
import io.reliefmesh.hub.core.StoredRecord;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.HubKnowledge;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A district hub running the real hub logic, which other nodes reach only through the network. Its
 * records and cursors are on disk and survive a crash; what it learned from neighbours does not.
 */
public final class HubNode {

    private final ReplicaId id;
    private final Network network;
    private final NodeClock clock;
    private final InMemoryStorage storage;
    private final InMemoryPeerCursors cursors = new InMemoryPeerCursors();
    private Hub hub;
    private PeerSync sync;
    private boolean up = true;

    public HubNode(String id, Network network, PhysicalClock time) {
        this.id = ReplicaId.of(id);
        this.network = Objects.requireNonNull(network, "network");
        this.clock = new NodeClock(time);
        this.storage = new InMemoryStorage(clock);
        start();
    }

    private void start() {
        hub = new Hub(id, storage);
        sync = new PeerSync(id, storage, cursors);
    }

    /** Stops the hub: it drops off the network and loses everything kept only in memory. */
    public void crash() {
        up = false;
        hub = null;
        sync = null;
        network.down(name());
    }

    /** Starts the hub again from what it had on disk. */
    public void restart() {
        start();
        up = true;
        network.up(name());
    }

    public boolean isUp() {
        return up;
    }

    public NodeClock clock() {
        return clock;
    }

    public ReplicaId id() {
        return id;
    }

    public String name() {
        return id.value();
    }

    Hub hub() {
        return hub;
    }

    PeerSync sync() {
        return sync;
    }

    /** Pulls everything new from {@code neighbour}. Returns false if it failed on the way. */
    public boolean catchUp(HubNode neighbour) {
        if (!up) {
            return false;
        }
        PeerLink link = new PeerLink() {
            @Override
            public PullResponse pull(PullRequest request) {
                return network.call(name(), neighbour.name(), "pull", () -> neighbour.hub().pull(request));
            }

            @Override
            public Optional<HubKnowledge> knowledge() {
                return Optional.of(network.call(name(), neighbour.name(), "knowledge",
                        () -> neighbour.sync().knowledge()));
            }
        };
        try {
            sync.catchUp(neighbour.id(), link);
            return true;
        } catch (NetworkFailure lost) {
            return false;
        }
    }

    /** Returns every record this hub holds, ordered by ID. */
    public List<ReliefRecord> records() {
        return storage.changedAfter(0, Integer.MAX_VALUE).stream()
                .map(StoredRecord::record)
                .sorted(Comparator.comparing(ReliefRecord::id))
                .toList();
    }
}
