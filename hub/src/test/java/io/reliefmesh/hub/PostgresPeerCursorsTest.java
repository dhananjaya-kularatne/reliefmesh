package io.reliefmesh.hub;

import io.reliefmesh.hub.core.PeerCursors;
import io.reliefmesh.hub.core.PeerCursorsContract;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@HubIntegrationTest
class PostgresPeerCursorsTest extends PeerCursorsContract {

    @Autowired
    private JdbcClient jdbc;

    @Override
    protected PeerCursors newCursors() {
        jdbc.sql("TRUNCATE peer_cursors").update();
        return new PostgresPeerCursors(jdbc);
    }
}
