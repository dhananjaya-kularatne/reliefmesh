package io.reliefmesh.hub;

import org.springframework.context.ApplicationListener;
import org.springframework.grpc.server.lifecycle.GrpcServerStartedEvent;

/**
 * Remembers the port the gRPC server started on. Tests start it on a random free port, so
 * several test runs on one machine never collide.
 */
public class GrpcServerPort implements ApplicationListener<GrpcServerStartedEvent> {

    private volatile int port = -1;

    @Override
    public void onApplicationEvent(GrpcServerStartedEvent event) {
        port = event.getPort();
    }

    /** Returns the port, once the server has started. */
    public int port() {
        if (port < 0) {
            throw new IllegalStateException("the gRPC server has not started");
        }
        return port;
    }
}
