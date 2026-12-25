package io.reliefmesh.hub;

import io.grpc.stub.StreamObserver;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.PeerSync;
import io.reliefmesh.sync.grpc.SyncProtos;
import io.reliefmesh.sync.grpc.v1.KnowledgeRequest;
import io.reliefmesh.sync.grpc.v1.KnowledgeResponse;
import io.reliefmesh.sync.grpc.v1.PullRequest;
import io.reliefmesh.sync.grpc.v1.PullResponse;
import io.reliefmesh.sync.grpc.v1.PushRequest;
import io.reliefmesh.sync.grpc.v1.PushResponse;
import io.reliefmesh.sync.grpc.v1.SyncServiceGrpc;
import java.util.Objects;

/** The hub's gRPC endpoint. It only converts between Protobuf and Java and calls {@link Hub}. */
final class SyncGrpcService extends SyncServiceGrpc.SyncServiceImplBase {

    private final Hub hub;
    private final PeerSync peers;

    SyncGrpcService(Hub hub, PeerSync peers) {
        this.hub = Objects.requireNonNull(hub, "hub");
        this.peers = Objects.requireNonNull(peers, "peers");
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

    @Override
    public void knowledge(KnowledgeRequest request, StreamObserver<KnowledgeResponse> responses) {
        responses.onNext(SyncProtos.toProto(peers.knowledge()));
        responses.onCompleted();
    }
}
