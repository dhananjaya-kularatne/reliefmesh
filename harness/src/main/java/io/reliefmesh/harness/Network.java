package io.reliefmesh.harness;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.function.Supplier;

/**
 * Calls between nodes over links that lose requests, lose answers, and deliver copies late. A
 * seeded random decides each fault, and every call is written to a trace.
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

    /**
     * Sends a request from {@code from} to {@code to}, where {@code handler} answers it. Throws
     * {@link NetworkFailure} when the request or its answer is lost.
     */
    public <A> A call(String from, String to, String what, Supplier<A> handler) {
        Conditions conditions = links.getOrDefault(link(from, to), everywhere);
        if (random.nextDouble() < conditions.lossChance()) {
            throw failed(from, to, what, "request lost");
        }
        A answer = handler.get();
        if (random.nextDouble() < conditions.duplicateChance()) {
            long delay = random.nextLong(conditions.maxDuplicateDelay().toMillis() + 1);
            note(from, to, what, "copy due in " + delay + " ms");
            scheduler.after(delay, () -> {
                note(from, to, what, "copy delivered");
                handler.get();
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
        trace.add(String.format(Locale.ROOT, "%d %s -> %s %s: %s",
                scheduler.clock().currentTimeMillis(), from, to, what, outcome));
    }

    private static String link(String a, String b) {
        return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
    }
}
