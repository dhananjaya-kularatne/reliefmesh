package io.reliefmesh.harness;

import io.reliefmesh.raft.InMemoryRaftStore;
import io.reliefmesh.raft.RaftConfig;
import io.reliefmesh.raft.RaftNode;
import io.reliefmesh.raft.RaftStore;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/** A Raft node that can crash. Its store survives a crash; everything else starts over. */
public final class RaftMember {

    private final String id;
    private final Set<String> members;
    private final RaftConfig config;
    private final Network network;
    private final Random random;
    private final RaftStore store = new InMemoryRaftStore();
    private RaftNode node;

    RaftMember(String id, Set<String> members, RaftConfig config, Network network, Random random) {
        this.id = Objects.requireNonNull(id, "id");
        this.members = Set.copyOf(members);
        this.config = Objects.requireNonNull(config, "config");
        this.network = Objects.requireNonNull(network, "network");
        this.random = Objects.requireNonNull(random, "random");
        start();
    }

    private void start() {
        node = new RaftNode(id, members, config, store, new Random(random.nextLong()));
    }

    /** Stops the node: it drops off the network and forgets all but its store. */
    public void crash() {
        node = null;
        network.down(id);
    }

    /** Starts the node again from its store. */
    public void restart() {
        start();
        network.up(id);
    }

    public boolean isUp() {
        return node != null;
    }

    public String id() {
        return id;
    }

    /** Returns the latest term saved, which a crash does not lose. */
    public long savedTerm() {
        return store.term();
    }

    /** Returns the running node. */
    public RaftNode node() {
        if (node == null) {
            throw new IllegalStateException(id + " is down");
        }
        return node;
    }
}
