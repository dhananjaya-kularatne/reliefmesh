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

/** A district hub running the real hub logic, which other nodes reach only through the network. */
public final class HubNode {

    private final ReplicaId id;
    private final Network network;
    private final InMemoryStorage storage;
    private final Hub hub;
    private final PeerSync sync;

    public HubNode(String id, Network network, PhysicalClock clock) {
        this.id = ReplicaId.of(id);
        this.network = Objects.requireNonNull(network, "network");
        this.storage = new InMemoryStorage(clock);
        this.hub = new Hub(this.id, storage);
        this.sync = new PeerSync(this.id, storage, new InMemoryPeerCursors());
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

    /** Pulls everything new from {@code neighbour}. Returns false if the link failed on the way. */
    public boolean catchUp(HubNode neighbour) {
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
