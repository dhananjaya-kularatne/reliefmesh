package io.reliefmesh.hub;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

@HubIntegrationTest
class HubApplicationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void starts() {
        assertThat(context.getEnvironment().getProperty("spring.application.name")).isEqualTo("reliefmesh-hub");
    }
}
