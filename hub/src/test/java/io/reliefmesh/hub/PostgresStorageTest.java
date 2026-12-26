package io.reliefmesh.hub;

import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.hub.core.Storage;
import io.reliefmesh.hub.core.StorageContract;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

/** Runs the storage contract, the same tests as the in-memory storage, against PostgreSQL. */
@HubIntegrationTest
class PostgresStorageTest extends StorageContract {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Override
    protected Storage newStorage(PhysicalClock clock) {
        jdbc.sql("TRUNCATE record_fields, records").update();
        return new PostgresStorage(jdbc, transactionManager, clock);
    }
}
