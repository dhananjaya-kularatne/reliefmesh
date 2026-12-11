package io.reliefmesh.crdt;

/**
 * A replicated data type whose copies can always be merged without conflicts. Changes travel as
 * deltas, which merge exactly like full copies.
 */
public interface Crdt<T extends Crdt<T>> {

    /**
     * Returns the combination of this state and {@code other}. Must be commutative, associative and
     * idempotent.
     */
    T merge(T other);
}
