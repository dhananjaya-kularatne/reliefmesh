package io.reliefmesh.sync;

/**
 * A hub confirming that it stored every change of a {@link PushRequest}.
 *
 * <p>The hub answers only after the changes are safely stored, so a device can remove them
 * from its outbox once it has this response. If the response never arrives, the device keeps
 * the changes and sends them again.
 *
 * @param accepted how many changes the hub stored
 */
public record PushResponse(int accepted) {

    public PushResponse {
        if (accepted < 0) {
            throw new IllegalArgumentException("accepted must not be negative: " + accepted);
        }
    }
}
