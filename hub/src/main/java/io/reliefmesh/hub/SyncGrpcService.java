package io.reliefmesh.hub;

import io.grpc.stub.StreamObserver;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.sync.grpc.SyncProtos;
import io.reliefmesh.sync.grpc.v1.PullRequest;
import io.reliefmesh.sync.grpc.v1.PullResponse;
import io.reliefmesh.sync.grpc.v1.PushRequest;
import io.reliefmesh.sync.grpc.v1.PushResponse;
import io.reliefmesh.sync.grpc.v1.SyncServiceGrpc;
import java.util.Objects;

/**
 * The hub's sync endpoint on the network. It only converts between Protobuf and the Java
 * types and calls {@link Hub}; the sync logic itself lives in {@code hub-core}.
 *
 * <p>The gRPC server runs every call on the hub's single thread (see
 * {@link GrpcConfiguration}), so calls reach {@link Hub} one at a time, as it requires.
 * Invalid requests throw {@link IllegalArgumentException}, which the client receives as
 * {@code INVALID_ARGUMENT}.
 */
final class SyncGrpcService extends SyncServiceGrpc.SyncServiceImplBase {

    private final Hub hub;

    SyncGrpcService(Hub hub) {
        this.hub = Objects.requireNonNull(hub, "hub");
    }

    @Override
    public void push(PushRequest request, StreamObserver<PushResponse> responses) {
        PushResponse response = SyncProtos.toProto(hub.push(SyncProtos.fromProto(request)));
        responses.onNext(response);
        responses.onCompleted();
    }

    @Override
    public void pull(PullRequest request, StreamObserver<PullResponse> responses) {
        PullResponse response = SyncProtos.toProto(hub.pull(SyncProtos.fromProto(request)));
        responses.onNext(response);
        responses.onCompleted();
    }
}
