package io.reliefmesh.raft;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Nodes whose messages are passed by hand, with no network in between. */
final class ManualCluster {

    static final RaftConfig CONFIG = new RaftConfig(10, 3);

    private final Set<String> members;
    private final Map<String, RaftStore> stores = new LinkedHashMap<>();
    private final Map<String, RaftNode> nodes = new LinkedHashMap<>();
    private final Set<String> cutOff = new HashSet<>();

    ManualCluster(String... ids) {
        members = Set.of(ids);
        for (String id : ids) {
            stores.put(id, new InMemoryRaftStore());
            nodes.put(id, newNode(id));
        }
    }

    RaftNode node(String id) {
        return nodes.get(id);
    }

    RaftStore store(String id) {
        return stores.get(id);
    }

    /** Starts {@code id} again from its store. */
    RaftNode restart(String id) {
        nodes.put(id, newNode(id));
        return nodes.get(id);
    }

    /** Drops every message to or from {@code id} until {@link #reconnect}. */
    void disconnect(String id) {
        cutOff.add(id);
    }

    void reconnect(String id) {
        cutOff.remove(id);
    }

    /** Ticks {@code id} alone until it campaigns, then delivers, so that it wins. */
    RaftNode elect(String id) {
        RaftNode node = nodes.get(id);
        tickUntil(node, () -> node.role() == Role.CANDIDATE);
        deliver();
        if (node.role() != Role.LEADER) {
            throw new AssertionError(id + " was not elected");
        }
        return node;
    }

    /** Ticks every node {@code ticks} times, delivering after each tick. */
    void run(int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            nodes.values().forEach(RaftNode::tick);
            deliver();
        }
    }

    /** Passes every request and answer until none are left, in the order they were sent. */
    void deliver() {
        Deque<Map.Entry<String, Outgoing>> queue = new ArrayDeque<>();
        nodes.forEach((id, node) -> node.takeOutgoing().forEach(out -> queue.add(Map.entry(id, out))));
        while (!queue.isEmpty()) {
            Map.Entry<String, Outgoing> next = queue.poll();
            String from = next.getKey();
            String to = next.getValue().to();
            if (cutOff.contains(from) || cutOff.contains(to)) {
                continue;
            }
            RaftNode sender = nodes.get(from);
            sender.receive(nodes.get(to).handle(next.getValue().request()));
            sender.takeOutgoing().forEach(out -> queue.add(Map.entry(from, out)));
        }
    }

    List<Entry> log(String id) {
        return stores.get(id).entries(1, Integer.MAX_VALUE);
    }

    static int tickUntil(RaftNode node, BooleanSupplier done) {
        for (int tick = 1; tick <= 1_000; tick++) {
            node.tick();
            if (done.getAsBoolean()) {
                return tick;
            }
        }
        throw new AssertionError("never happened");
    }

    static AppendRequest heartbeat(long term, String leader) {
        return new AppendRequest(term, leader, 0, 0, List.of(), 0);
    }

    private RaftNode newNode(String id) {
        return new RaftNode(id, members, CONFIG, stores.get(id), new Random(id.hashCode()));
    }
}
