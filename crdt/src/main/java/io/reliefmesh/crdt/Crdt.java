package io.reliefmesh.crdt;

/**
 * A replicated data type whose copies can always be merged without conflicts.
 *
 * <p>Each replica changes its own copy independently, even while disconnected. When two
 * copies meet, {@link #merge} combines them. Because merge is commutative, associative and
 * idempotent, replicas that have received the same changes end up in the same state, whatever
 * order the changes arrived in and however many times each one arrived.
 *
 * <p>Changes are shipped as deltas: a small value of the same type that holds only what
 * changed. A delta is merged exactly like a full copy.
 *
 * @param <T> the implementing type, so that a type can only be merged with itself
 */
public interface Crdt<T extends Crdt<T>> {

    /**
     * Returns the combination of this state and {@code other}. Neither input is changed.
     *
     * <p>Implementations must make merge commutative ({@code a.merge(b)} equals
     * {@code b.merge(a)}), associative ({@code a.merge(b).merge(c)} equals
     * {@code a.merge(b.merge(c))}) and idempotent ({@code a.merge(a)} equals {@code a}).
     */
    T merge(T other);
}
