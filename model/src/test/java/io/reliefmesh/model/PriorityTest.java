package io.reliefmesh.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PriorityTest {

    @Test
    void reportsAboutPeopleAreUrgent() {
        assertThat(Priority.URGENT.kinds()).containsExactlyInAnyOrder(RecordKind.RESCUE_REQUEST, RecordKind.MISSING_PERSON);
        assertThat(Priority.ROUTINE.kinds()).containsExactlyInAnyOrder(RecordKind.SHELTER_STATUS, RecordKind.SUPPLY_NEED);
    }

    @Test
    void everyKindHasExactlyOnePriority() {
        Set<RecordKind> seen = new HashSet<>();
        for (Priority priority : Priority.values()) {
            for (RecordKind kind : priority.kinds()) {
                assertThat(seen.add(kind)).isTrue();
                assertThat(kind.priority()).isEqualTo(priority);
            }
        }
        assertThat(seen).containsExactlyInAnyOrder(RecordKind.values());
    }

    @Test
    void urgentComesFirst() {
        assertThat(Priority.values()).containsExactly(Priority.URGENT, Priority.ROUTINE);
    }
}
