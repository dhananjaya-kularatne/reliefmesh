package io.reliefmesh.crdt.set;

import io.reliefmesh.crdt.Crdt;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.Dot;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * An add-wins observed-remove set. Each add gets a unique dot, and a remove deletes only the dots
 * it has seen. Immutable.
 */
public record OrSet<E>(Map<E, Set<Dot>> entries, Set<Dot> context) implements Crdt<OrSet<E>> {

    public OrSet {
        Objects.requireNonNull(entries, "entries");
        Set<Dot> contextCopy = Set.copyOf(Objects.requireNonNull(context, "context"));
        Map<E, Set<Dot>> entriesCopy = new HashMap<>();
        Set<Dot> used = new HashSet<>();
        entries.forEach((element, dots) -> {
            Objects.requireNonNull(element, "element");
            Set<Dot> dotsCopy = Set.copyOf(Objects.requireNonNull(dots, "dots"));
            for (Dot dot : dotsCopy) {
                if (!contextCopy.contains(dot)) {
                    throw new IllegalArgumentException("dot " + dot + " of " + element + " is not in the context");
                }
                if (!used.add(dot)) {
                    throw new IllegalArgumentException("dot " + dot + " belongs to more than one element");
                }
            }
            if (!dotsCopy.isEmpty()) {
                entriesCopy.put(element, dotsCopy);
            }
        });
        entries = Map.copyOf(entriesCopy);
        context = contextCopy;
    }

    /** Returns a set with no elements that has seen nothing. */
    public static <E> OrSet<E> empty() {
        return new OrSet<>(Map.of(), Set.of());
    }

    /** Returns true if {@code element} is in the set. */
    public boolean contains(E element) {
        return entries.containsKey(Objects.requireNonNull(element, "element"));
    }

    /** Returns the elements in the set. */
    public Set<E> elements() {
        return entries.keySet();
    }

    /**
     * Returns only the change that adding {@code element} makes: a new dot that replaces its older
     * ones.
     */
    public OrSet<E> addDelta(ReplicaId replica, E element) {
        Objects.requireNonNull(replica, "replica");
        Objects.requireNonNull(element, "element");
        Dot dot = nextDot(replica);
        Set<Dot> covered = new HashSet<>(entries.getOrDefault(element, Set.of()));
        covered.add(dot);
        return new OrSet<>(Map.of(element, Set.of(dot)), covered);
    }

    /**
     * Returns only the change that removing {@code element} makes. Adds this replica has not seen
     * stay.
     */
    public OrSet<E> removeDelta(E element) {
        Objects.requireNonNull(element, "element");
        return new OrSet<>(Map.of(), entries.getOrDefault(element, Set.of()));
    }

    /** Returns this set with {@code element} added on {@code replica}. */
    public OrSet<E> add(ReplicaId replica, E element) {
        return merge(addDelta(replica, element));
    }

    /** Returns this set with {@code element} removed. */
    public OrSet<E> remove(E element) {
        return merge(removeDelta(element));
    }

    /** Keeps a dot if both sides have it, or one side has it and the other has never seen it. */
    @Override
    public OrSet<E> merge(OrSet<E> other) {
        Objects.requireNonNull(other, "other");
        Set<E> elements = new HashSet<>(entries.keySet());
        elements.addAll(other.entries.keySet());

        Map<E, Set<Dot>> merged = new HashMap<>();
        for (E element : elements) {
            Set<Dot> mine = entries.getOrDefault(element, Set.of());
            Set<Dot> theirs = other.entries.getOrDefault(element, Set.of());
            Set<Dot> kept = new HashSet<>();
            for (Dot dot : mine) {
                if (theirs.contains(dot) || !other.context.contains(dot)) {
                    kept.add(dot);
                }
            }
            for (Dot dot : theirs) {
                if (mine.contains(dot) || !context.contains(dot)) {
                    kept.add(dot);
                }
            }
            merged.put(element, kept);
        }

        Set<Dot> mergedContext = new HashSet<>(context);
        mergedContext.addAll(other.context);
        return new OrSet<>(merged, mergedContext);
    }

    /** The next unused dot for {@code replica}: one past the highest one seen. */
    private Dot nextDot(ReplicaId replica) {
        long highest = 0;
        for (Dot dot : context) {
            if (dot.replica().equals(replica)) {
                highest = Math.max(highest, dot.counter());
            }
        }
        return new Dot(replica, Math.addExact(highest, 1));
    }
}
