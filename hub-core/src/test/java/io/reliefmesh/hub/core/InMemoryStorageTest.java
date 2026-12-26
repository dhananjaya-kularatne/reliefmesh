package io.reliefmesh.hub.core;

import io.reliefmesh.crdt.clock.PhysicalClock;

class InMemoryStorageTest extends StorageContract {

    @Override
    protected Storage newStorage(PhysicalClock clock) {
        return new InMemoryStorage(clock);
    }
}
