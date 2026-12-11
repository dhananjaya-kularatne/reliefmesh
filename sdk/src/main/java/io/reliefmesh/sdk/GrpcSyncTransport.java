package io.reliefmesh.sdk;

import io.grpc.Channel;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import io.reliefmesh.sync.grpc.SyncProtos;
import io.reliefmesh.sync.grpc.v1.SyncServiceGrpc;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Reaches a hub over gRPC.
 *
 * <p>The app creates the channel and passes it in, because the right network library depends
 * on the platform: OkHttp on Android, Netty on a laptop, in-process in tests. The app also
 * owns the channel and shuts it down; one channel can serve many syncs.
 *
 * <p>Each call must finish within {@code timeout}, so a sync on a weak connection fails and is
 * retried later instead of hanging. Failures are thrown as gRPC's
 * {@link io.grpc.StatusRuntimeException}.
 */
public final class GrpcSyncTransport implements SyncTransport {

    private final SyncServiceGrpc.SyncServiceBlockingStub stub;
    private final long timeoutMillis;

    public GrpcSyncTransport(Channel channel, Duration timeout) {
        this.stub = SyncServiceGrpc.newBlockingStub(Objects.requireNonNull(channel, "channel"));
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive: " + timeout);
        }
        this.timeoutMillis = timeout.toMillis();
    }

    @Override
    public PushResponse push(PushRequest request) {
        return SyncProtos.fromProto(withDeadline().push(SyncProtos.toProto(request)));
    }

    @Override
    public PullResponse pull(PullRequest request) {
        return SyncProtos.fromProto(withDeadline().pull(SyncProtos.toProto(request)));
    }

    // A deadline is a point in time, so each call gets a new one.
    private SyncServiceGrpc.SyncServiceBlockingStub withDeadline() {
        return stub.withDeadlineAfter(timeoutMillis, TimeUnit.MILLISECONDS);
    }
}
