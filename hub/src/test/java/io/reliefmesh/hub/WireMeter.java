package io.reliefmesh.hub;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ClientStreamTracer;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import java.util.concurrent.atomic.AtomicLong;

/** Counts the bytes a client sends and receives, as messages and as they travel on the network. */
final class WireMeter implements ClientInterceptor {

    final AtomicLong sent = new AtomicLong();
    final AtomicLong sentOnWire = new AtomicLong();
    final AtomicLong received = new AtomicLong();
    final AtomicLong receivedOnWire = new AtomicLong();

    @Override
    public <Q, A> ClientCall<Q, A> interceptCall(MethodDescriptor<Q, A> method, CallOptions options, Channel next) {
        return next.newCall(method, options.withStreamTracerFactory(new ClientStreamTracer.Factory() {
            @Override
            public ClientStreamTracer newClientStreamTracer(ClientStreamTracer.StreamInfo info, Metadata headers) {
                return new ClientStreamTracer() {
                    @Override
                    public void outboundUncompressedSize(long bytes) {
                        sent.addAndGet(bytes);
                    }

                    @Override
                    public void outboundWireSize(long bytes) {
                        sentOnWire.addAndGet(bytes);
                    }

                    @Override
                    public void inboundUncompressedSize(long bytes) {
                        received.addAndGet(bytes);
                    }

                    @Override
                    public void inboundWireSize(long bytes) {
                        receivedOnWire.addAndGet(bytes);
                    }
                };
            }
        }));
    }
}
