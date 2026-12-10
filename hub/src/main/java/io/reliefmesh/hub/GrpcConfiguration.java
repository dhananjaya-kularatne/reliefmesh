package io.reliefmesh.hub;

import io.grpc.ServerBuilder;
import io.grpc.Status;
import io.reliefmesh.hub.core.Hub;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.ServerBuilderCustomizer;
import org.springframework.grpc.server.exception.GrpcExceptionHandler;

/** Puts the hub on the network as a gRPC service. */
@Configuration(proxyBeanMethods = false)
class GrpcConfiguration {

    @Bean
    SyncGrpcService syncGrpcService(Hub hub) {
        return new SyncGrpcService(hub);
    }

    @Bean
    HubThread hubThread() {
        return new HubThread();
    }

    /** Runs every gRPC call on the hub's single thread. */
    @Bean
    <T extends ServerBuilder<T>> ServerBuilderCustomizer<T> runCallsOnTheHubThread(HubThread hubThread) {
        return builder -> builder.executor(hubThread.executor());
    }

    /**
     * Answers a request the hub rejects, such as a malformed record or a change that cannot be
     * merged, with {@code INVALID_ARGUMENT} and the reason. Retrying such a request will not
     * help, which this status tells the device. Any other error is left to the default
     * handling, and the device retries later.
     */
    @Bean
    GrpcExceptionHandler invalidRequests() {
        return exception -> exception instanceof IllegalArgumentException
                ? Status.INVALID_ARGUMENT.withDescription(exception.getMessage()).asException()
                : null;
    }
}
