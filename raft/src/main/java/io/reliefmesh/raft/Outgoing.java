package io.reliefmesh.raft;

import java.util.Objects;

/** A request a node wants sent to {@code to}. */
public record Outgoing(String to, Request request) {

    public Outgoing {
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(request, "request");
    }
}
