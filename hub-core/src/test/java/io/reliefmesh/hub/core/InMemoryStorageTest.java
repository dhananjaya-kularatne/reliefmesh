package io.reliefmesh.hub.core;

class InMemoryStorageTest extends StorageContract {

    @Override
    protected Storage newStorage() {
        return new InMemoryStorage();
    }
}
