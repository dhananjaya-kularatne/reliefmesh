package io.reliefmesh.hub;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The single thread that runs every hub call, so calls never overlap and positions appear in order.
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
