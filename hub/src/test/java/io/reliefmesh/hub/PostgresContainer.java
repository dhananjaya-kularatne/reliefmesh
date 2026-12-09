package io.reliefmesh.hub;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A real PostgreSQL in Docker for tests. Spring Boot points the hub's database connection at
 * it. Test classes that import this share one container, because Spring reuses the same test
 * context.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresContainer {

    /** The version the hub is tested against. */
    public static final String IMAGE = "postgres:18-alpine";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(IMAGE);
    }
}
