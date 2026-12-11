package io.reliefmesh.hub;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.Storage;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

/** Connects the hub logic to PostgreSQL. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(HubProperties.class)
class HubConfiguration {

    @Bean
    PostgresStorage storage(JdbcClient jdbc, PlatformTransactionManager transactionManager) {
        return new PostgresStorage(jdbc, transactionManager);
    }

    @Bean
    Hub hub(HubProperties properties, Storage storage) {
        return new Hub(ReplicaId.of(properties.id()), storage);
    }
}
