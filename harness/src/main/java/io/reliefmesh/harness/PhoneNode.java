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

/**
 * A volunteer's phone running the real SDK, which reaches hubs only through the network. Its store
 * is on disk and survives a crash; the device itself starts again.
 */
public final class PhoneNode {

    /** How far ahead another clock may be before this phone stops following it. */
    static final Duration MAX_DRIFT = Duration.ofMinutes(5);

    private final String name;
    private final String home;
    private final Network network;
    private final NodeClock clock;
    private final Random random;
    private final InMemoryLocalStore store = new InMemoryLocalStore();
    private Device device;

    /** {@code home} names the hub of the phone's district. */
    public PhoneNode(String name, String home, Network network, PhysicalClock time, Random random) {
        this.name = Objects.requireNonNull(name, "name");
        this.home = Objects.requireNonNull(home, "home");
        this.network = Objects.requireNonNull(network, "network");
        this.clock = new NodeClock(time);
        this.random = Objects.requireNonNull(random, "random");
        start();
    }

    private void start() {
        device = new Device(ReplicaId.of(name), store, clock, random, MAX_DRIFT);
    }

    /** Turns the phone off: it drops off the network, and the app stops. */
    public void crash() {
        device = null;
        network.down(name);
    }

    /** Turns the phone on again; the app opens its store where it left off. */
    public void restart() {
        start();
        network.up(name);
    }

    public boolean isUp() {
        return device != null;
    }

    public NodeClock clock() {
        return clock;
    }

    public String name() {
        return name;
    }

    public String home() {
        return home;
    }

    /** Returns the running device. Throws if the phone is off. */
    public Device device() {
        if (device == null) {
            throw new IllegalStateException(name + " is off");
        }
        return device;
    }

    /** Syncs with {@code hub}. Returns false if the device gave up as the link kept failing. */
    public boolean sync(HubNode hub) {
        if (device == null) {
            return false;
        }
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
