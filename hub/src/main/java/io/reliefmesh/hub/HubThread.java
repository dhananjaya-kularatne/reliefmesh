package io.reliefmesh.hub;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The one thread that runs every call to the hub: the hub's event loop.
 *
 * <p>Requests from many devices arrive at the same time, but the hub handles them one after
 * the other. That keeps the hub logic free of locks, and it is what guarantees that positions
 * become visible in order: a device can never see position 18 while 17 is still being
 * written. One hub stores one district's changes, so a single thread is enough.
 */
final class HubThread implements AutoCloseable {

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor(Thread.ofPlatform().name("hub").factory());

    Executor executor() {
        return executor;
    }

    /** Stops accepting new work. Called by Spring after the gRPC server has stopped. */
    @Override
    public void close() {
        executor.shutdown();
    }
}
