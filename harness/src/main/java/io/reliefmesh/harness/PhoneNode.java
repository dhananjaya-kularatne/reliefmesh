package io.reliefmesh.harness;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.sdk.Device;
import io.reliefmesh.sdk.InMemoryLocalStore;
import io.reliefmesh.sdk.SyncTransport;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.Random;

/** A volunteer's phone running the real SDK, which reaches hubs only through the network. */
public final class PhoneNode {

    /** How far ahead another clock may be before this phone stops following it. */
    static final Duration MAX_DRIFT = Duration.ofMinutes(5);

    private final String name;
    private final Network network;
    private final Device device;

    public PhoneNode(String name, Network network, PhysicalClock clock, Random random) {
        this.name = Objects.requireNonNull(name, "name");
        this.network = Objects.requireNonNull(network, "network");
        this.device = new Device(ReplicaId.of(name), new InMemoryLocalStore(), clock, random, MAX_DRIFT);
    }

    public String name() {
        return name;
    }

    public Device device() {
        return device;
    }

    /** Syncs with {@code hub}. Returns false if the device gave up as the link kept failing. */
    public boolean sync(HubNode hub) {
        SyncTransport transport = new SyncTransport() {
            @Override
            public PushResponse push(PushRequest request) {
                return network.call(name, hub.name(), "push", () -> hub.hub().push(request));
            }

            @Override
            public PullResponse pull(PullRequest request) {
                return network.call(name, hub.name(), "pull", () -> hub.hub().pull(request));
            }
        };
        try {
            device.sync(transport);
            return true;
        } catch (NetworkFailure lost) {
            return false;
        }
    }
}
