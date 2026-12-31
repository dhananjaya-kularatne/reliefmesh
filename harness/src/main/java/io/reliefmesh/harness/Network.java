package io.reliefmesh.harness;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Calls between nodes over links that lose requests, lose answers, and deliver copies late. Nodes
 * can be down and the network split. A seeded random decides each fault, and all goes in a trace.
 */
public final class Network {

    /**
     * How a link misbehaves. A lost answer means the call ran but the caller never heard back. A
     * copy of a request may arrive again up to {@code maxDuplicateDelay} later.
     */
    public record Conditions(double lossChance, double lostAnswerChance, double duplicateChance,
                             Duration maxDuplicateDelay) {

        /** A link that never fails. */
        public static final Conditions PERFECT = new Conditions(0, 0, 0, Duration.ZERO);

        public Conditions {
            requireChance(lossChance, "lossChance");
            requireChance(lostAnswerChance, "lostAnswerChance");
            requireChance(duplicateChance, "duplicateChance");
            Objects.requireNonNull(maxDuplicateDelay, "maxDuplicateDelay");
            if (maxDuplicateDelay.isNegative()) {
                throw new IllegalArgumentException("maxDuplicateDelay must not be negative: " + maxDuplicateDelay);
            }
        }

        private static void requireChance(double chance, String name) {
            if (!(chance >= 0 && chance <= 1)) {
                throw new IllegalArgumentException(name + " must be between 0 and 1: " + chance);
            }
        }
    }

    private final Scheduler scheduler;
    private final Random random;
    private final Map<String, Conditions> links = new HashMap<>();
    private final List<String> trace = new ArrayList<>();
    private final Set<String> down = new HashSet<>();
    private Set<String> cutOff = Set.of();
    private Conditions everywhere = Conditions.PERFECT;

    public Network(Scheduler scheduler, Random random) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.random = Objects.requireNonNull(random, "random");
    }

    /** Sets the conditions of every link that has none of its own. */
    public void conditions(Conditions conditions) {
        everywhere = Objects.requireNonNull(conditions, "conditions");
    }

    /** Sets the conditions of the link between {@code a} and {@code b}, both ways. */
    public void conditions(String a, String b, Conditions conditions) {
        links.put(link(a, b), Objects.requireNonNull(conditions, "conditions"));
    }

    /** Clears every link's own conditions, so all follow the ones set for everywhere. */
    public void resetLinks() {
        links.clear();
    }

    /** Splits the network in two: {@code side} reaches only itself, and the rest only the rest. */
    public void split(Set<String> side) {
        cutOff = Set.copyOf(side);
        record("split off " + cutOff.stream().sorted().toList());
    }

    /** Joins the two sides again. */
    public void heal() {
        cutOff = Set.of();
        record("healed");
    }

    /** Takes {@code node} off the network, as when it crashes: nothing reaches it or leaves it. */
    public void down(String node) {
        down.add(node);
        record(node + " down");
    }

    /** Puts {@code node} back on the network. */
    public void up(String node) {
        down.remove(node);
        record(node + " up");
    }

    /** Returns whether a call from {@code from} can reach {@code to} now. */
    public boolean reachable(String from, String to) {
        return !down.contains(from) && !down.contains(to) && cutOff.contains(from) == cutOff.contains(to);
    }

    /** Writes an event, such as a fault, to the trace. */
    public void record(String event) {
        trace.add(String.format(Locale.ROOT, "%d %s", scheduler.clock().currentTimeMillis(), event));
    }

    /**
     * Sends a request from {@code from} to {@code to}, where {@code handler} answers it. Throws
     * {@link NetworkFailure} when the request or its answer is lost, or {@code to} is unreachable.
     */
    public <A> A call(String from, String to, String what, Supplier<A> handler) {
        if (!reachable(from, to)) {
            throw failed(from, to, what, "unreachable");
        }
        Conditions conditions = links.getOrDefault(link(from, to), everywhere);
        if (random.nextDouble() < conditions.lossChance()) {
            throw failed(from, to, what, "request lost");
        }
        A answer = handler.get();
        if (random.nextDouble() < conditions.duplicateChance()) {
            long delay = random.nextLong(conditions.maxDuplicateDelay().toMillis() + 1);
            note(from, to, what, "copy due in " + delay + " ms");
            scheduler.after(delay, () -> {
                // Already on its way, so it arrives even if the sender went down since.
                if (!down.contains(to) && cutOff.contains(from) == cutOff.contains(to)) {
                    note(from, to, what, "copy delivered");
                    handler.get();
                } else {
                    note(from, to, what, "copy dropped, unreachable");
                }
            });
        }
        if (random.nextDouble() < conditions.lostAnswerChance()) {
            throw failed(from, to, what, "answer lost");
        }
        note(from, to, what, "answered");
        return answer;
    }

    /** Returns every call so far, in order, with its time and what happened. */
    public List<String> trace() {
        return List.copyOf(trace);
    }

    private NetworkFailure failed(String from, String to, String what, String outcome) {
        note(from, to, what, outcome);
        return new NetworkFailure(from + " -> " + to + " " + what + ": " + outcome);
    }

    private void note(String from, String to, String what, String outcome) {
        record(from + " -> " + to + " " + what + ": " + outcome);
    }

    private static String link(String a, String b) {
        return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
    }
}
