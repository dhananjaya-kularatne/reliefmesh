package io.reliefmesh.sdk;

class InMemoryLocalStoreTest extends LocalStoreContract {

    @Override
    LocalStore newStore() {
        return new InMemoryLocalStore();
    }
}
