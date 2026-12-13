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
 * Reaches a hub over gRPC on a channel the app provides, compressed with gzip. Each call has a
 * deadline so a weak connection fails instead of hanging.
 */
public final class GrpcSyncTransport implements SyncTransport {

    private final SyncServiceGrpc.SyncServiceBlockingStub stub;
    private final long timeoutMillis;

    public GrpcSyncTransport(Channel channel, Duration timeout) {
        // gzip makes requests much smaller; every gRPC server can read it.
        this.stub = SyncServiceGrpc.newBlockingStub(Objects.requireNonNull(channel, "channel")).withCompression("gzip");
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
