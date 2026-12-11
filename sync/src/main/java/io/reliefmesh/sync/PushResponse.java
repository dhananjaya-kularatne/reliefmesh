package io.reliefmesh.sync;

/** A hub confirming it stored every change, so the device can drop them from its outbox. */
public record PushResponse(int accepted) {

    public PushResponse {
        if (accepted < 0) {
            throw new IllegalArgumentException("accepted must not be negative: " + accepted);
        }
    }
}
