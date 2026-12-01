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
 * An observed-remove set with add-wins semantics, such as the list of missing persons.
 *
 * <p>Every add gives the element a new {@link Dot}, a tag unique to that add. A remove deletes
 * only the dots its replica has seen. So when one replica removes an element while another
 * adds it at the same time, the add's new dot was not seen by the remove and survives: the
 * add wins. For a missing persons list, a new report is never lost to a concurrent "found".
 *
 * <p>The state has two parts:
 *
 * <ul>
 *   <li>{@code entries}: each element in the set, with the dots of the adds that keep it there.
 *   <li>{@code context}: every dot this replica has seen, including the dots of adds that were
 *       later removed. It is what lets a merge tell "removed here" apart from "not seen here
 *       yet".
 * </ul>
 *
 * <p>The context grows with every add and is never shrunk here. Compacting it is part of
 * garbage collection, which needs agreement between replicas and is handled separately.
 *
 * <p>Immutable: changes return a new set.
 *
 * @param <E> the type of the elements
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
     * Returns only the change that adding {@code element} on {@code replica} makes. The add
     * gets a new dot, and also replaces the element's older dots, which keeps one dot per add
     * instead of letting them pile up.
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
     * Returns only the change that removing {@code element} makes: the dots of the adds this
     * replica has seen, marked as seen and no longer present. Adds this replica has not seen
     * are not affected. Removing an element that is not in the set changes nothing.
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

    /**
     * For each element, keeps a dot if both sides have it, or if one side has it and the other
     * side has never seen it. A dot one side has seen but no longer has was removed there, so
     * it is dropped. The contexts are combined.
     */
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
