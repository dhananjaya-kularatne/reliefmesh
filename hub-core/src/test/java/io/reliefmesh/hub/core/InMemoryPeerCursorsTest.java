package io.reliefmesh.hub.core;

class InMemoryPeerCursorsTest extends PeerCursorsContract {

    @Override
    protected PeerCursors newCursors() {
        return new InMemoryPeerCursors();
    }
}
