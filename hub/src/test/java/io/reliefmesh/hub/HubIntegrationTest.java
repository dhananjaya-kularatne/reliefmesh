package io.reliefmesh.hub;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Runs a test class against the whole hub service, connected to a real PostgreSQL in Docker.
 *
 * <p>Every test class uses this same setup, so Spring starts the service and the database
 * once and shares them between the classes.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = "reliefmesh.hub.id=" + HubIntegrationTest.HUB_ID)
@Import(PostgresContainer.class)
public @interface HubIntegrationTest {

    /** The ID of the hub under test. */
    String HUB_ID = "hub-test";
}
