package io.reliefmesh.sdk;

import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Random;
import java.util.function.Supplier;

/**
 * A connection that drops calls at random, the two ways a real one does: before the request
 * reaches the hub, or after the hub handled it but before the answer arrives.
 */
final class FlakyTransport implements SyncTransport {

    private final SyncTransport hub;
    private final Random random;
    private final double failureRate;

    FlakyTransport(SyncTransport hub, Random random, double failureRate) {
        this.hub = hub;
        this.random = random;
        this.failureRate = failureRate;
    }

    @Override
    public PushResponse push(PushRequest request) {
        return call(() -> hub.push(request));
    }

    @Override
    public PullResponse pull(PullRequest request) {
        return call(() -> hub.pull(request));
    }

    private <T> T call(Supplier<T> handle) {
        if (random.nextDouble() < failureRate) {
            throw new UncheckedIOException(new IOException("lost before reaching the hub"));
        }
        T answer = handle.get();
        if (random.nextDouble() < failureRate) {
            throw new UncheckedIOException(new IOException("answer lost on the way back"));
        }
        return answer;
    }
}
