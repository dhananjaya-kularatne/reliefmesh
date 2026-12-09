package io.reliefmesh.hub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The district hub service. It only wires the hub logic from {@code hub-core} to the outside
 * world: configuration, the database and the network. The logic itself stays in plain Java so
 * it can also run inside the deterministic simulation.
 */
@SpringBootApplication
public class HubApplication {

    public static void main(String[] args) {
        SpringApplication.run(HubApplication.class, args);
    }
}
