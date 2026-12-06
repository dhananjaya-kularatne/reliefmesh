package io.reliefmesh.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.model.ReliefRecord;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PushTest {

    @Test
    void aPushCarriesTheChanges() {
        List<ReliefRecord> changes = Records.rescues(3);

        assertThat(new PushRequest(changes).changes()).isEqualTo(changes);
    }

    @Test
    void aPushKeepsItsOwnCopyOfTheChanges() {
        List<ReliefRecord> changes = new ArrayList<>(Records.rescues(1));
        PushRequest push = new PushRequest(changes);

        changes.add(Records.rescue(99));

        assertThat(push.changes()).hasSize(1);
    }

    @Test
    void aPushMayCarryUpToTheLimit() {
        assertThat(new PushRequest(Records.rescues(SyncLimits.MAX_RECORDS_PER_MESSAGE)).changes())
                .hasSize(SyncLimits.MAX_RECORDS_PER_MESSAGE);
    }

    @Test
    void rejectsAPushOverTheLimit() {
        List<ReliefRecord> tooMany = Records.rescues(SyncLimits.MAX_RECORDS_PER_MESSAGE + 1);

        assertThatThrownBy(() -> new PushRequest(tooMany))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("more than " + SyncLimits.MAX_RECORDS_PER_MESSAGE);
    }

    @Test
    void rejectsAnEmptyPush() {
        assertThatThrownBy(() -> new PushRequest(List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one change");
    }

    @Test
    void theResponseSaysHowManyWereStored() {
        assertThat(new PushResponse(3).accepted()).isEqualTo(3);
        assertThatThrownBy(() -> new PushResponse(-1)).isInstanceOf(IllegalArgumentException.class);
    }
}
