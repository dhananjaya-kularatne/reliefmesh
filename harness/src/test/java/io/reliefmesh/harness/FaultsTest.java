package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.reliefmesh.harness.Faults.Chances;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class FaultsTest {

    private static final Chances NONE = new Chances(0, 0, 0, 0, 0, Duration.ZERO);

    private final Districts districts = new Districts(new Random(3), 3, 2);
    private final List<PhoneNode> phones = districts.phones.stream().flatMap(List::stream).toList();

    private Faults faults(Chances chances) {
        return new Faults(districts.network, new Random(4), districts.hubs, phones, chances);
    }

    @Test
    void crashesAndRestartsNodes() {
        Faults crashes = faults(new Chances(1, 0, 0, 0, 0, Duration.ZERO));
        for (int i = 0; i < 20; i++) {
            crashes.step();
        }
        assertThat(downCount()).isPositive();

        Faults restarts = faults(new Chances(0, 1, 0, 0, 0, Duration.ZERO));
        for (int i = 0; i < 20; i++) {
            restarts.step();
        }
        assertThat(downCount()).isZero();
    }

    @Test
    void aSplitCutsOffDistrictsWithTheirPhones() {
        faults(new Chances(0, 0, 1, 0, 0, Duration.ZERO)).step();

        HubNode first = districts.hubs.getFirst();
        HubNode last = districts.hubs.getLast();
        assertThat(districts.network.reachable(first.name(), last.name())).isFalse();
        assertThat(districts.network.reachable(districts.phones.getFirst().getFirst().name(), first.name())).isTrue();
        assertThat(districts.network.reachable(districts.phones.getLast().getFirst().name(), last.name())).isTrue();
    }

    @Test
    void repairingRestartsEverythingAndHeals() {
        Faults all = faults(new Chances(1, 0, 1, 0, 0, Duration.ZERO));
        for (int i = 0; i < 10; i++) {
            all.step();
        }

        all.repairAll();

        assertThat(downCount()).isZero();
        assertThat(districts.network.reachable(districts.hubs.getFirst().name(), districts.hubs.getLast().name()))
                .isTrue();
    }

    @Test
    void movesClocksWithinTheLimit() {
        Faults jumps = faults(new Chances(0, 0, 0, 0, 1, Duration.ofMinutes(10)));
        for (int i = 0; i < 50; i++) {
            jumps.step();
        }

        List<Long> offsets = phones.stream().map(phone -> phone.clock().offset()).toList();
        assertThat(offsets).anyMatch(offset -> offset != 0);
        assertThat(districts.network.trace()).anyMatch(line -> line.contains("clock of"));
    }

    @Test
    void doesNothingWithoutChances() {
        Faults none = faults(NONE);
        for (int i = 0; i < 20; i++) {
            none.step();
        }

        assertThat(downCount()).isZero();
        assertThat(districts.network.trace()).isEmpty();
    }

    @Test
    void rejectsChancesOutsideZeroToOne() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Chances(2, 0, 0, 0, 0, Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new Chances(0, 0, 0, 0, 0, Duration.ofSeconds(-1)));
    }

    private long downCount() {
        return districts.hubs.stream().filter(hub -> !hub.isUp()).count()
                + phones.stream().filter(phone -> !phone.isUp()).count();
    }
}
