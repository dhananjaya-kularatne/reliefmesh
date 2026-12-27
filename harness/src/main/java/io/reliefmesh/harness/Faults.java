package io.reliefmesh.harness;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/**
 * Breaks things at random, each step: crashes and restarts hubs and phones, splits and heals the
 * network, and moves clocks. Every fault goes in the network's trace.
 */
public final class Faults {

    /** How likely each fault is in one step, and how far one clock jump may go either way. */
    public record Chances(double crash, double restart, double split, double heal, double clockJump,
                          Duration maxJump) {

        public Chances {
            for (double chance : new double[] {crash, restart, split, heal, clockJump}) {
                if (!(chance >= 0 && chance <= 1)) {
                    throw new IllegalArgumentException("chances must be between 0 and 1: " + chance);
                }
            }
            Objects.requireNonNull(maxJump, "maxJump");
            if (maxJump.isNegative()) {
                throw new IllegalArgumentException("maxJump must not be negative: " + maxJump);
            }
        }
    }

    private final Network network;
    private final Random random;
    private final List<HubNode> hubs;
    private final List<PhoneNode> phones;
    private final Chances chances;
    private boolean split;

    public Faults(Network network, Random random, List<HubNode> hubs, List<PhoneNode> phones, Chances chances) {
        this.network = Objects.requireNonNull(network, "network");
        this.random = Objects.requireNonNull(random, "random");
        this.hubs = List.copyOf(hubs);
        this.phones = List.copyOf(phones);
        this.chances = Objects.requireNonNull(chances, "chances");
    }

    /** Maybe applies one fault of each kind. */
    public void step() {
        if (random.nextDouble() < chances.crash()) {
            crashOne();
        }
        if (random.nextDouble() < chances.restart()) {
            restartOne();
        }
        if (!split && hubs.size() > 1 && random.nextDouble() < chances.split()) {
            splitOffDistricts();
        } else if (split && random.nextDouble() < chances.heal()) {
            network.heal();
            split = false;
        }
        if (random.nextDouble() < chances.clockJump()) {
            jumpOneClock();
        }
    }

    /** Restarts every node and heals the network. Clocks stay where they are. */
    public void repairAll() {
        hubs.stream().filter(hub -> !hub.isUp()).forEach(HubNode::restart);
        phones.stream().filter(phone -> !phone.isUp()).forEach(PhoneNode::restart);
        if (split) {
            network.heal();
            split = false;
        }
    }

    private void crashOne() {
        int node = random.nextInt(hubs.size() + phones.size());
        if (node < hubs.size()) {
            if (hubs.get(node).isUp()) {
                hubs.get(node).crash();
            }
        } else if (phones.get(node - hubs.size()).isUp()) {
            phones.get(node - hubs.size()).crash();
        }
    }

    private void restartOne() {
        List<Runnable> down = new ArrayList<>();
        hubs.stream().filter(hub -> !hub.isUp()).forEach(hub -> down.add(hub::restart));
        phones.stream().filter(phone -> !phone.isUp()).forEach(phone -> down.add(phone::restart));
        if (!down.isEmpty()) {
            down.get(random.nextInt(down.size())).run();
        }
    }

    // Cuts the line of hubs in two, so the districts on one side, and their phones, are cut off.
    private void splitOffDistricts() {
        int cut = random.nextInt(1, hubs.size());
        Set<String> side = new HashSet<>();
        for (int d = 0; d < cut; d++) {
            side.add(hubs.get(d).name());
        }
        for (PhoneNode phone : phones) {
            if (side.contains(phone.home())) {
                side.add(phone.name());
            }
        }
        network.split(side);
        split = true;
    }

    private void jumpOneClock() {
        int node = random.nextInt(hubs.size() + phones.size());
        NodeClock clock = node < hubs.size() ? hubs.get(node).clock() : phones.get(node - hubs.size()).clock();
        long jump = random.nextLong(-chances.maxJump().toMillis(), chances.maxJump().toMillis() + 1);
        clock.shift(jump);
        String name = node < hubs.size() ? hubs.get(node).name() : phones.get(node - hubs.size()).name();
        network.record("clock of " + name + " moved " + jump + " ms");
    }
}
