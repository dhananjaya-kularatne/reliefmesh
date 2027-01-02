package io.reliefmesh.harness;

import io.reliefmesh.raft.AppendRequest;
import io.reliefmesh.raft.Outgoing;
import io.reliefmesh.raft.RaftConfig;
import io.reliefmesh.raft.Response;
import io.reliefmesh.raft.VoteRequest;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;

/** Raft members that reach each other only through the network, moved on one tick at a time. */
public final class RaftCluster {

    public static final Duration TICK = Duration.ofMillis(10);

    private final Scheduler scheduler;
    private final Network network;
    private final Map<String, RaftMember> members = new LinkedHashMap<>();

    public RaftCluster(Scheduler scheduler, Network network, List<String> ids, RaftConfig config, Random random) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.network = Objects.requireNonNull(network, "network");
        Set<String> all = Set.copyOf(ids);
        for (String id : ids) {
            members.put(id, new RaftMember(id, all, config, network, new Random(random.nextLong())));
        }
    }

    /** Lets one tick pass: late copies arrive, then every running member ticks and sends. */
    public void tick() {
        scheduler.runUntil(scheduler.clock().currentTimeMillis() + TICK.toMillis());
        for (RaftMember member : members.values()) {
            if (member.isUp()) {
                member.node().tick();
                send(member);
            }
        }
        members.values().stream().filter(RaftMember::isUp).forEach(RaftMember::apply);
    }

    /** Proposes {@code command} at member {@code id}, and sends what that starts. */
    public OptionalLong propose(String id, String command) {
        RaftMember member = members.get(id);
        OptionalLong index = member.node().propose(command);
        send(member);
        return index;
    }

    public Collection<RaftMember> members() {
        return members.values();
    }

    public RaftMember member(String id) {
        return members.get(id);
    }

    // Sends each request and hands back its answer, which may make the sender send more.
    private void send(RaftMember from) {
        Deque<Outgoing> queue = new ArrayDeque<>(from.node().takeOutgoing());
        while (!queue.isEmpty() && from.isUp()) {
            Outgoing next = queue.poll();
            String what = switch (next.request()) {
                case VoteRequest vote -> "vote in term " + vote.term();
                case AppendRequest append -> "append " + append.entries().size() + " in term " + append.term();
            };
            try {
                Response answer = network.call(from.id(), next.to(), what,
                        () -> members.get(next.to()).node().handle(next.request()));
                from.node().receive(answer);
            } catch (NetworkFailure lost) {
                // Raft sends again on its own: a heartbeat or a new election follows.
            }
            queue.addAll(from.node().takeOutgoing());
        }
    }
}
