package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.register.LwwRegister;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.time.Duration;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** What survives when a hub or phone crashes, and what does not. */
class NodesTest {

    private final Scheduler scheduler = new Scheduler(new SimulatedClock(Districts.START));
    private final Network network = new Network(scheduler, new Random(1));
    private final HubNode colombo = new HubNode("hub-colombo", network, scheduler.clock());
    private final HubNode gampaha = new HubNode("hub-gampaha", network, scheduler.clock());
    private final PhoneNode kamal = new PhoneNode("phone-kamal", "hub-colombo", network, scheduler.clock(),
            new Random(2));

    @Test
    void aCrashedHubCannotBeReachedNorPull() {
        colombo.crash();

        assertThat(colombo.isUp()).isFalse();
        assertThat(kamal.sync(colombo)).isFalse();
        assertThat(gampaha.catchUp(colombo)).isFalse();
        assertThat(colombo.catchUp(gampaha)).isFalse();
    }

    @Test
    void aRestartedHubKeepsItsRecordsAndCursorsButForgetsWhatOthersHold() {
        kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(colombo);
        gampaha.catchUp(colombo);
        colombo.catchUp(gampaha);
        Set<ReplicaId> region = Set.of(colombo.id(), gampaha.id());
        assertThat(colombo.sync().heldEverywhere(region)).isEqualTo(1);

        colombo.crash();
        colombo.restart();

        assertThat(colombo.records()).hasSize(1);
        assertThat(colombo.sync().heldEverywhere(region)).as("learned again after the next catch-up").isZero();
        assertThat(colombo.sync().nextRequest(gampaha.id()).after()).isPresent();
        assertThat(kamal.sync(colombo)).isTrue();
    }

    @Test
    void aPhoneTurnedOffKeepsItsRecordsAndOutbox() {
        RecordId id = kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));

        kamal.crash();
        assertThatIllegalStateException().isThrownBy(kamal::device);
        assertThat(kamal.sync(colombo)).isFalse();
        kamal.restart();

        assertThat(kamal.device().get(id)).isPresent();
        assertThat(kamal.device().pendingChanges()).isEqualTo(1);
        assertThat(kamal.sync(colombo)).isTrue();
        assertThat(colombo.records()).extracting(ReliefRecord::id).containsExactly(id);
    }

    @Test
    void aPhoneWhoseClockWentBackStillMakesLaterChanges() {
        RecordId id = kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.crash();
        kamal.clock().shift(-Duration.ofHours(1).toMillis());
        kamal.restart();

        kamal.device().set(id, "people", "6");

        assertThat(kamal.device().get(id).orElseThrow().get("people")).contains("6");
        assertThat(timestamp(kamal.device().get(id).orElseThrow(), "people").wallTime())
                .isGreaterThanOrEqualTo(Districts.START);
    }

    @Test
    void aNodeClockMovesBothWays() {
        NodeClock clock = new NodeClock(scheduler.clock());
        clock.shift(5_000);
        clock.shift(-8_000);

        assertThat(clock.offset()).isEqualTo(-3_000);
        assertThat(clock.currentTimeMillis()).isEqualTo(Districts.START - 3_000);
    }

    private static HlcTimestamp timestamp(ReliefRecord record, String field) {
        LwwRegister<?> register = record.fields().fields().get(field);
        return register.timestamp();
    }
}
