package io.reliefmesh.sdk;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.InMemoryStorage;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/**
 * The sync promise: however devices change records offline, and however often the connection
 * drops, once every device syncs over a working connection they all hold the same records.
 */
class SyncConvergenceTest {

    private static final Duration MAX_DRIFT = Duration.ofMinutes(1);
    private static final String[] FIELDS = {"location", "people", "situation", "status"};

    @Test
    void devicesAgreeOnceEveryoneSyncs() {
        Randomized.check(200, random -> {
            DirectTransport hub = new DirectTransport(new Hub(ReplicaId.of("hub-kaduwela"), new InMemoryStorage()));
            SyncTransport flaky = new FlakyTransport(hub, random, 0.3);
            List<Device> devices = new ArrayList<>();
            List<AtomicLong> clocks = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                // Clocks a few seconds apart, as real phones are.
                AtomicLong time = new AtomicLong(1_764_547_200_000L + random.nextInt(10_000));
                clocks.add(time);
                devices.add(new Device(ReplicaId.of("phone-" + i), new InMemoryLocalStore(), time::get,
                        new Random(random.nextLong()), MAX_DRIFT));
            }

            for (int step = 0; step < 40; step++) {
                int index = random.nextInt(devices.size());
                Device device = devices.get(index);
                clocks.get(index).addAndGet(random.nextInt(1_000));
                act(device, flaky, random);
            }

            // Everyone sends what they have, then everyone receives what the others sent.
            devices.forEach(device -> device.sync(hub));
            devices.forEach(device -> device.sync(hub));

            List<ReliefRecord> expected = devices.getFirst().records();
            for (Device device : devices) {
                assertThat(device.pendingChanges()).isZero();
                assertThat(device.records()).isEqualTo(expected);
            }
        });
    }

    private static void act(Device device, SyncTransport transport, Random random) {
        List<ReliefRecord> records = device.records();
        int choice = random.nextInt(4);
        if (choice == 0 || records.isEmpty()) {
            device.create(RecordKind.RESCUE_REQUEST, Map.of("people", Integer.toString(random.nextInt(10))));
            return;
        }
        RecordId id = records.get(random.nextInt(records.size())).id();
        String field = FIELDS[random.nextInt(FIELDS.length)];
        switch (choice) {
            case 1 -> device.set(id, field, field.equals("people") ? Integer.toString(random.nextInt(10)) : "v" + random.nextInt(5));
            case 2 -> device.clear(id, field);
            default -> {
                try {
                    device.sync(transport);
                } catch (RuntimeException dropped) {
                    // The connection dropped; the device tries again later.
                }
            }
        }
    }
}
