package io.reliefmesh.harness;

/** A call that did not get through, or whose answer never came back. */
public final class NetworkFailure extends RuntimeException {

    NetworkFailure(String message) {
        super(message);
    }
}
