package io.reliefmesh.crdt.clock;

/** How two version vectors relate. */
public enum Causality {

    /** Both have seen exactly the same changes. */
    EQUAL,

    /** This one has seen less: the other has everything this one has, and more. */
    BEFORE,

    /** This one has seen more: it has everything the other has, and more. */
    AFTER,

    /** Each has seen changes the other has not. Neither happened before the other. */
    CONCURRENT
}
