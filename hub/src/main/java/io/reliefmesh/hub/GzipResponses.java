package io.reliefmesh.hub;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;

/** Compresses every answer with gzip. gRPC sends it uncompressed to a device that cannot read gzip. */
final class GzipResponses implements ServerInterceptor {

    @Override
    public <Q, A> ServerCall.Listener<Q> interceptCall(ServerCall<Q, A> call, Metadata headers,
                                                       ServerCallHandler<Q, A> next) {
        call.setCompression("gzip");
        return next.startCall(call, headers);
    }
}
