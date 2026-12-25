package io.reliefmesh.hub;

import io.grpc.ServerBuilder;
import io.grpc.Status;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.PeerSync;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.grpc.server.ServerBuilderCustomizer;
import org.springframework.grpc.server.exception.GrpcExceptionHandler;

/** Puts the hub on the network as a gRPC service. */
@Configuration(proxyBeanMethods = false)
class GrpcConfiguration {

    @Bean
    SyncGrpcService syncGrpcService(Hub hub, PeerSync peers) {
        return new SyncGrpcService(hub, peers);
    }

    @Bean
    HubThread hubThread() {
        return new HubThread();
    }

    /** Answers are mostly repeated field names and places, so gzip makes them much smaller. */
    @Bean
    @GlobalServerInterceptor
    GzipResponses gzipResponses() {
        return new GzipResponses();
    }

    /** Runs every gRPC call on the hub's single thread. */
    @Bean
    <T extends ServerBuilder<T>> ServerBuilderCustomizer<T> runCallsOnTheHubThread(HubThread hubThread) {
        return builder -> builder.executor(hubThread.executor());
    }

    /**
     * Answers a rejected request with {@code INVALID_ARGUMENT}, telling the device not to retry it.
     */
    @Bean
    GrpcExceptionHandler invalidRequests() {
        return exception -> exception instanceof IllegalArgumentException
                ? Status.INVALID_ARGUMENT.withDescription(exception.getMessage()).asException()
                : null;
    }
}
