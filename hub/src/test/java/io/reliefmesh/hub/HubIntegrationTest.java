package io.reliefmesh.hub;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Runs a test class against the whole hub service, with PostgreSQL in Docker and gRPC on a random
 * port.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "reliefmesh.hub.id=" + HubIntegrationTest.HUB_ID,
        // A random free port; GrpcServerPort tells tests which one.
        "spring.grpc.server.port=0"})
@Import({PostgresContainer.class, GrpcServerPort.class})
public @interface HubIntegrationTest {

    /** The ID of the hub under test. */
    String HUB_ID = "hub-test";
}
