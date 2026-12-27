package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.harness.Network.Conditions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NetworkTest {

    private final Scheduler scheduler = new Scheduler(new SimulatedClock(0));
    private final Network network = new Network(scheduler, new Random(1));
    private final List<Long> handled = new ArrayList<>();

    private String call(String from, String to) {
        return network.call(from, to, "pull", () -> {
            handled.add(scheduler.clock().currentTimeMillis());
            return "page";
        });
    }

    @Test
    void aPerfectLinkAnswersEveryCall() {
        for (int i = 0; i < 100; i++) {
            assertThat(call("phone-kamal", "hub-colombo")).isEqualTo("page");
        }

        assertThat(handled).hasSize(100);
        assertThat(network.trace()).allMatch(line -> line.endsWith("answered"));
    }

    @Test
    void aLostRequestNeverReachesTheOtherSide() {
        network.conditions(new Conditions(1, 0, 0, Duration.ZERO));

        assertThatThrownBy(() -> call("phone-kamal", "hub-colombo"))
                .isInstanceOf(NetworkFailure.class)
                .hasMessage("phone-kamal -> hub-colombo pull: request lost");
        assertThat(handled).isEmpty();
    }

    @Test
    void aLostAnswerMeansTheCallRanButTheCallerNeverHeard() {
        network.conditions(new Conditions(0, 1, 0, Duration.ZERO));

        assertThatThrownBy(() -> call("phone-kamal", "hub-colombo")).isInstanceOf(NetworkFailure.class);
        assertThat(handled).containsExactly(0L);
    }

    @Test
    void aCopyOfARequestArrivesAgainLater() {
        network.conditions(new Conditions(0, 0, 1, Duration.ofSeconds(10)));

        call("phone-kamal", "hub-colombo");
        assertThat(handled).containsExactly(0L);

        scheduler.runUntil(10_000);
        assertThat(handled).hasSize(2);
        assertThat(handled.get(1)).isBetween(0L, 10_000L);
        assertThat(network.trace()).anyMatch(line -> line.endsWith("copy delivered"));
    }

    @Test
    void aLinkCanHaveItsOwnConditionsBothWays() {
        network.conditions("hub-colombo", "hub-kandy", new Conditions(1, 0, 0, Duration.ZERO));

        assertThatThrownBy(() -> call("hub-kandy", "hub-colombo")).isInstanceOf(NetworkFailure.class);
        assertThatThrownBy(() -> call("hub-colombo", "hub-kandy")).isInstanceOf(NetworkFailure.class);
        assertThat(call("hub-colombo", "hub-gampaha")).isEqualTo("page");

        network.resetLinks();
        assertThat(call("hub-colombo", "hub-kandy")).isEqualTo("page");
    }

    @Test
    void theSameSeedLosesTheSameCalls() {
        assertThat(lossyTrace(7)).isEqualTo(lossyTrace(7)).isNotEqualTo(lossyTrace(8));
    }

    private static List<String> lossyTrace(long seed) {
        Scheduler scheduler = new Scheduler(new SimulatedClock(0));
        Network network = new Network(scheduler, new Random(seed));
        network.conditions(new Conditions(0.3, 0.3, 0.3, Duration.ofSeconds(5)));
        for (int i = 0; i < 50; i++) {
            try {
                network.call("phone-kamal", "hub-colombo", "push", () -> "ok");
            } catch (NetworkFailure lost) {
                // Part of the trace.
            }
            scheduler.runUntil(scheduler.clock().currentTimeMillis() + 1_000);
        }
        return network.trace();
    }

    @Test
    void rejectsChancesOutsideZeroToOne() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Conditions(1.5, 0, 0, Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new Conditions(0, Double.NaN, 0, Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new Conditions(0, 0, 0, Duration.ofSeconds(-1)));
    }

    @Test
    void aSplitCutsOffOneSideFromTheOtherUntilItHeals() {
        network.split(Set.of("hub-kandy", "phone-nimali"));

        assertThatThrownBy(() -> call("hub-colombo", "hub-kandy")).hasMessageEndingWith("unreachable");
        assertThatThrownBy(() -> call("phone-nimali", "hub-colombo")).isInstanceOf(NetworkFailure.class);
        assertThat(call("phone-nimali", "hub-kandy")).isEqualTo("page");
        assertThat(call("phone-kamal", "hub-colombo")).isEqualTo("page");

        network.heal();
        assertThat(call("hub-colombo", "hub-kandy")).isEqualTo("page");
    }

    @Test
    void nothingReachesOrLeavesANodeThatIsDown() {
        network.down("hub-colombo");

        assertThatThrownBy(() -> call("phone-kamal", "hub-colombo")).isInstanceOf(NetworkFailure.class);
        assertThatThrownBy(() -> call("hub-colombo", "hub-kandy")).isInstanceOf(NetworkFailure.class);
        assertThat(handled).isEmpty();

        network.up("hub-colombo");
        assertThat(call("phone-kamal", "hub-colombo")).isEqualTo("page");
    }

    @Test
    void aLateCopyIsDroppedIfItsReceiverWentDownButNotItsSender() {
        network.conditions(new Conditions(0, 0, 1, Duration.ofSeconds(10)));
        call("phone-kamal", "hub-colombo");
        call("phone-nimali", "hub-kandy");

        network.down("hub-colombo");
        network.down("phone-nimali");
        scheduler.runUntil(10_000);

        assertThat(handled).hasSize(3);
        assertThat(network.trace())
                .anyMatch(line -> line.endsWith("phone-kamal -> hub-colombo pull: copy dropped, unreachable"))
                .anyMatch(line -> line.endsWith("phone-nimali -> hub-kandy pull: copy delivered"));
    }
}
