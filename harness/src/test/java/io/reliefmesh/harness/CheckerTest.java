package io.reliefmesh.harness;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.model.RecordKind;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** The checker notices each kind of broken promise, and stays quiet when nothing is broken. */
class CheckerTest {

    private final Scheduler scheduler = new Scheduler(new SimulatedClock(Districts.START));
    private final Network network = new Network(scheduler, new Random(1));
    private BrokenStorage colomboDisk;
    private BrokenStorage gampahaDisk;
    private final HubNode colombo = new HubNode("hub-colombo", network, scheduler.clock(),
            clock -> colomboDisk = new BrokenStorage(clock));
    private final HubNode gampaha = new HubNode("hub-gampaha", network, scheduler.clock(),
            clock -> gampahaDisk = new BrokenStorage(clock));
    private final PhoneNode kamal = new PhoneNode("phone-kamal", "hub-colombo", network, scheduler.clock(),
            new Random(2));
    private final Checker checker = new Checker(List.of(colombo, gampaha), List.of(kamal), scheduler.clock());

    @Test
    void aHealthyRunPassesAndConverges() {
        kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(colombo);
        gampaha.catchUp(colombo);
        colombo.catchUp(gampaha);

        assertThatCode(checker::afterStep).doesNotThrowAnyException();
        assertThatCode(checker::converged).doesNotThrowAnyException();
    }

    @Test
    void aHubThatLosesARecordIsCaught() {
        kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(colombo);
        checker.afterStep();

        colomboDisk.forgetting = true;

        assertThatThrownBy(checker::afterStep).isInstanceOf(InvariantViolation.class)
                .hasMessageContaining("hub-colombo lost record");
    }

    @Test
    void aCrashedHubIsStillCheckedForLosses() {
        kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(colombo);
        checker.afterStep();

        colombo.crash();
        colomboDisk.forgetting = true;

        assertThatThrownBy(checker::afterStep).hasMessageContaining("hub-colombo lost record");
    }

    @Test
    void aHubThatDropsAChangeItAcknowledgedIsCaught() {
        colomboDisk.ignoringWrites = true;
        kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(colombo);

        assertThatThrownBy(checker::afterStep).isInstanceOf(InvariantViolation.class)
                .hasMessageContaining("hub-colombo acknowledged a change it does not hold");
    }

    @Test
    void aHubThatCountsOnARecordOthersNoLongerHoldIsCaught() {
        kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(colombo);
        gampaha.catchUp(colombo);
        colombo.catchUp(gampaha);
        checker.afterStep();

        gampahaDisk.forgetting = true;

        assertThatThrownBy(checker::afterStep).isInstanceOf(InvariantViolation.class)
                .hasMessageContaining("hub-colombo thinks every hub holds")
                .hasMessageContaining("but hub-gampaha does not");
    }

    @Test
    void hubsThatDisagreeHaveNotConverged() {
        kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(colombo);

        assertThatThrownBy(checker::converged).isInstanceOf(InvariantViolation.class)
                .hasMessageContaining("hub-gampaha holds other records than hub-colombo");
    }

    @Test
    void aPhoneWithChangesToSendHasNotConverged() {
        kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));

        assertThatThrownBy(checker::converged).isInstanceOf(InvariantViolation.class)
                .hasMessageContaining("phone-kamal still has 1 changes to send");
    }

    @Test
    void aViolationSaysWhenItHappened() {
        kamal.device().create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));

        assertThatThrownBy(checker::converged).hasMessageStartingWith("at " + Districts.START + ": ");
    }
}
