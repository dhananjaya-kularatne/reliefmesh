package io.reliefmesh.harness;

import io.reliefmesh.harness.Network.Conditions;
import io.reliefmesh.raft.RaftConfig;
import io.reliefmesh.raft.Role;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;

/** A Raft cluster on the simulated network, checked after every tick, with faults if asked. */
final class Cluster {

    static final RaftConfig CONFIG = new RaftConfig(15, 5);

    final Random random;
    final Scheduler scheduler = new Scheduler(new SimulatedClock(Districts.START));
    final Network network;
    final RaftCluster raft;
    final RaftChecker checker;
    private double crashChance;
    private double restartChance;
    private double splitChance;
    private double healChance;
    private double proposeChance;
    private final List<String> proposed = new ArrayList<>();

    Cluster(Random random, int size) {
        this.random = random;
        this.network = new Network(scheduler, new Random(random.nextLong()));
        List<String> ids = IntStream.range(0, size).mapToObj(i -> "node-" + (char) ('a' + i)).toList();
        this.raft = new RaftCluster(scheduler, network, ids, CONFIG, new Random(random.nextLong()));
        this.checker = new RaftChecker(raft, scheduler.clock());
    }

    /** From now on, each tick may crash or restart a member, or split or heal the network. */
    void faults(double crash, double restart, double split, double heal) {
        crashChance = crash;
        restartChance = restart;
        splitChance = split;
        healChance = heal;
    }

    /** From now on, each tick may propose a new command at a random running member. */
    void proposals(double chance) {
        proposeChance = chance;
    }

    /** Returns every command proposed, whether a leader took it or not. */
    List<String> proposed() {
        return List.copyOf(proposed);
    }

    /** Proposes {@code command} at the agreed leader, which must take it. */
    void propose(String leader, String command) {
        proposed.add(command);
        if (raft.propose(leader, command).isEmpty()) {
            throw new AssertionError(leader + " did not take " + command);
        }
    }

    /** Ticks until every running member has applied {@code command}. */
    void awaitApplied(String command, int maxTicks) {
        for (int tick = 0; tick < maxTicks; tick++) {
            if (raft.members().stream().filter(RaftMember::isUp)
                    .allMatch(member -> member.applied().contains(command))) {
                return;
            }
            tick();
        }
        throw new AssertionError(command + " was not applied everywhere within " + maxTicks + " ticks");
    }

    void tick() {
        injectFaults();
        proposeAtRandom();
        raft.tick();
        checker.afterTick();
    }

    void run(int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            tick();
        }
    }

    /** Restarts every member, heals the network, makes it perfect and lets late copies arrive. */
    void repair() {
        faults(0, 0, 0, 0);
        proposals(0);
        raft.members().stream().filter(member -> !member.isUp()).forEach(RaftMember::restart);
        network.heal();
        network.resetLinks();
        network.conditions(Conditions.PERFECT);
        scheduler.runUntil(scheduler.clock().currentTimeMillis() + Duration.ofHours(1).toMillis());
    }

    /** Ticks until every member follows the same leader in the same term, and returns it. */
    String awaitLeader(int maxTicks) {
        for (int tick = 0; tick < maxTicks; tick++) {
            Optional<String> agreed = agreedLeader();
            if (agreed.isPresent()) {
                return agreed.get();
            }
            tick();
        }
        throw new AssertionError("no leader agreed on within " + maxTicks + " ticks");
    }

    /** Returns the leader that every running member knows, in one shared term. */
    Optional<String> agreedLeader() {
        List<RaftMember> up = raft.members().stream().filter(RaftMember::isUp).toList();
        if (up.isEmpty()) {
            return Optional.empty();
        }
        Optional<String> leader = up.getFirst().node().leader();
        long term = up.getFirst().node().term();
        boolean agreed = leader.isPresent() && up.stream().allMatch(member -> member.node().leader().equals(leader)
                && member.node().term() == term);
        return agreed && raft.member(leader.get()).isUp()
                && raft.member(leader.get()).node().role() == Role.LEADER ? leader : Optional.empty();
    }

    private void proposeAtRandom() {
        if (proposeChance > 0 && random.nextDouble() < proposeChance) {
            List<RaftMember> up = raft.members().stream().filter(RaftMember::isUp).toList();
            if (!up.isEmpty()) {
                String command = "command-" + proposed.size();
                proposed.add(command);
                raft.propose(up.get(random.nextInt(up.size())).id(), command);
            }
        }
    }

    private void injectFaults() {
        List<RaftMember> members = List.copyOf(raft.members());
        RaftMember member = members.get(random.nextInt(members.size()));
        if (member.isUp() && random.nextDouble() < crashChance) {
            network.record(member.id() + " down");
            member.crash();
        } else if (!member.isUp() && random.nextDouble() < restartChance) {
            network.record(member.id() + " up");
            member.restart();
        }
        double roll = random.nextDouble();
        if (roll < splitChance) {
            Set<String> side = new HashSet<>();
            members.forEach(each -> {
                if (random.nextBoolean()) {
                    side.add(each.id());
                }
            });
            network.record("split off " + side);
            network.split(side);
        } else if (roll < splitChance + healChance) {
            network.heal();
        }
    }
}
