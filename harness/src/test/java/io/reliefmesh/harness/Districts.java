package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.harness.Network.Conditions;
import io.reliefmesh.model.FieldType;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sdk.Device;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Hubs in a line, each with its own phones, all reaching each other only through one network.
 * Each step is one simulated minute, and a seed always gives the same run.
 */
final class Districts {

    static final long START = 1_764_547_200_000L;
    static final Duration MINUTE = Duration.ofMinutes(1);

    final Random random;
    final Scheduler scheduler = new Scheduler(new SimulatedClock(START));
    final Network network;
    final List<HubNode> hubs = new ArrayList<>();
    final List<List<PhoneNode>> phones = new ArrayList<>();
    private Faults faults;

    Districts(Random random, int districts, int phonesEach) {
        this.random = random;
        this.network = new Network(scheduler, new Random(random.nextLong()));
        for (int d = 0; d < districts; d++) {
            hubs.add(new HubNode("hub-" + (char) ('a' + d), network, scheduler.clock()));
            List<PhoneNode> here = new ArrayList<>();
            for (int p = 0; p < phonesEach; p++) {
                here.add(new PhoneNode("phone-" + (char) ('a' + d) + p, hubs.getLast().name(), network,
                        scheduler.clock(), new Random(random.nextLong())));
            }
            phones.add(here);
        }
    }

    /** Adds faults to every step from now on: crashes, network splits and clock jumps. */
    Faults withFaults(Faults.Chances chances) {
        faults = new Faults(network, new Random(random.nextLong()), hubs,
                phones.stream().flatMap(List::stream).toList(), chances);
        return faults;
    }

    /** Returns conditions with each fault up to {@code worst} likely. */
    static Conditions randomConditions(Random random, double worst) {
        return new Conditions(random.nextDouble(worst), random.nextDouble(worst), random.nextDouble(worst),
                Duration.ofMinutes(random.nextInt(0, 10)));
    }

    /** One minute: late copies arrive, phones change and sync records, and hubs catch up. */
    void step() {
        scheduler.runUntil(now() + MINUTE.toMillis());
        if (faults != null) {
            faults.step();
        }
        for (int d = 0; d < hubs.size(); d++) {
            for (PhoneNode phone : phones.get(d)) {
                if (!phone.isUp()) {
                    continue;
                }
                if (random.nextInt(3) == 0) {
                    change(phone.device());
                }
                if (random.nextInt(4) == 0) {
                    phone.sync(hubs.get(d));
                }
            }
            if (hubs.size() > 1 && random.nextInt(3) == 0) {
                hubs.get(d).catchUp(hubs.get(neighbour(d)));
            }
        }
    }

    /** Repairs every fault, makes the network perfect, lets late copies arrive, then syncs all. */
    void settle() {
        if (faults != null) {
            faults.repairAll();
        }
        network.resetLinks();
        network.conditions(Conditions.PERFECT);
        scheduler.runUntil(now() + Duration.ofHours(1).toMillis());
        forEachPhone((phone, hub) -> assertThat(phone.sync(hub)).isTrue());
        for (int round = 0; round < 2 * hubs.size(); round++) {
            for (int d = 0; d < hubs.size(); d++) {
                if (d > 0) {
                    assertThat(hubs.get(d).catchUp(hubs.get(d - 1))).isTrue();
                }
                if (d < hubs.size() - 1) {
                    assertThat(hubs.get(d).catchUp(hubs.get(d + 1))).isTrue();
                }
            }
        }
        forEachPhone((phone, hub) -> assertThat(phone.sync(hub)).isTrue());
    }

    /** Every hub holds the same records, and every phone holds those with nothing left to send. */
    void assertConverged() {
        List<ReliefRecord> expected = hubs.getFirst().records();
        for (HubNode hub : hubs) {
            assertThat(hub.records()).as(hub.name()).isEqualTo(expected);
        }
        forEachPhone((phone, hub) -> {
            assertThat(phone.device().records()).as(phone.name()).isEqualTo(expected);
            assertThat(phone.device().pendingChanges()).as(phone.name()).isZero();
        });
    }

    long now() {
        return scheduler.clock().currentTimeMillis();
    }

    private int neighbour(int d) {
        if (d == 0) {
            return 1;
        }
        if (d == hubs.size() - 1) {
            return d - 1;
        }
        return random.nextBoolean() ? d - 1 : d + 1;
    }

    private interface PhoneAndHub {
        void accept(PhoneNode phone, HubNode hub);
    }

    private void forEachPhone(PhoneAndHub action) {
        for (int d = 0; d < hubs.size(); d++) {
            for (PhoneNode phone : phones.get(d)) {
                action.accept(phone, hubs.get(d));
            }
        }
    }

    /** Creates a record, or sets or clears a field of one the phone already has. */
    private void change(Device device) {
        List<ReliefRecord> known = device.records();
        if (known.isEmpty() || random.nextInt(4) == 0) {
            RecordKind kind = RecordKind.values()[random.nextInt(RecordKind.values().length)];
            String field = randomField(kind);
            device.create(kind, Map.of(field, randomValue(kind, field)));
            return;
        }
        ReliefRecord record = known.get(random.nextInt(known.size()));
        String field = randomField(record.kind());
        if (random.nextInt(4) == 0) {
            device.clear(record.id(), field);
        } else {
            device.set(record.id(), field, randomValue(record.kind(), field));
        }
    }

    private String randomField(RecordKind kind) {
        List<String> fields = kind.fields().keySet().stream().sorted().toList();
        return fields.get(random.nextInt(fields.size()));
    }

    private String randomValue(RecordKind kind, String field) {
        return kind.typeOf(field) == FieldType.COUNT
                ? Integer.toString(random.nextInt(50))
                : "text-" + random.nextInt(50);
    }
}
