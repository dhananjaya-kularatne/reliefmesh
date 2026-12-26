package io.reliefmesh.hub;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.PeerCursors;
import io.reliefmesh.hub.core.PeerSync;
import io.reliefmesh.hub.core.Storage;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

/** Connects the hub logic to PostgreSQL and to its neighbour hubs. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(HubProperties.class)
class HubConfiguration {

    @Bean
    PostgresStorage storage(JdbcClient jdbc, PlatformTransactionManager transactionManager) {
        return new PostgresStorage(jdbc, transactionManager, PhysicalClock.system());
    }

    @Bean
    Hub hub(HubProperties properties, Storage storage) {
        return new Hub(ReplicaId.of(properties.id()), storage);
    }

    @Bean
    PostgresPeerCursors peerCursors(JdbcClient jdbc) {
        return new PostgresPeerCursors(jdbc);
    }

    @Bean
    PeerSync peerSync(HubProperties properties, Storage storage, PeerCursors cursors) {
        return new PeerSync(ReplicaId.of(properties.id()), storage, cursors);
    }

    @Bean
    TombstoneCleanup tombstoneCleanup(HubProperties properties, PeerSync sync, Storage storage, HubThread hubThread) {
        return new TombstoneCleanup(properties, sync, storage, hubThread, PhysicalClock.system());
    }

    @Bean
    PeerLinks peerLinks(HubProperties properties, PeerSync sync, HubThread hubThread) {
        return new PeerLinks(properties, sync, hubThread);
    }
}
