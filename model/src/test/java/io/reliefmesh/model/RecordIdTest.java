package io.reliefmesh.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.clock.PhysicalClock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RecordIdTest {

    private static final long DEC_1_2025 = 1_764_547_200_000L;

    @Test
    void isAVersion7Uuid() {
        RecordId id = RecordId.generate(() -> DEC_1_2025, new Random(1));

        assertThat(id.value().version()).isEqualTo(7);
        assertThat(id.value().variant()).isEqualTo(2);
    }

    @Test
    void containsTheTimeItWasCreated() {
        RecordId id = RecordId.generate(() -> DEC_1_2025, new Random(1));

        assertThat(id.createdAtMillis()).isEqualTo(DEC_1_2025);
    }

    @Test
    void isReproducibleWithTheSameClockAndRandomSeed() {
        RecordId first = RecordId.generate(() -> DEC_1_2025, new Random(42));
        RecordId second = RecordId.generate(() -> DEC_1_2025, new Random(42));

        assertThat(first).isEqualTo(second);
    }

    @Test
    void idsCreatedInTheSameMillisecondAreStillDifferent() {
        Random random = new Random(7);
        Set<RecordId> ids = new HashSet<>();

        for (int i = 0; i < 10_000; i++) {
            ids.add(RecordId.generate(() -> DEC_1_2025, random));
        }

        assertThat(ids).hasSize(10_000);
    }

    @Test
    void laterIdsSortAfterEarlierOnes() {
        Random random = new Random(3);
        List<RecordId> ids = new ArrayList<>();
        for (long millis = DEC_1_2025; millis < DEC_1_2025 + 1_000; millis += 10) {
            long at = millis;
            ids.add(RecordId.generate(() -> at, random));
        }

        assertThat(ids).isSorted();
    }

    @Test
    void sortsLikeItsTextForm() {
        RecordId low = RecordId.parse("00000000-0000-7000-8000-000000000000");
        RecordId high = RecordId.parse("ffffffff-ffff-7fff-bfff-ffffffffffff");

        assertThat(low).isLessThan(high);
        assertThat(low.toString()).isLessThan(high.toString());
    }

    @Test
    void readsBackFromItsTextForm() {
        RecordId id = RecordId.generate(() -> DEC_1_2025, new Random(5));

        assertThat(RecordId.parse(id.toString())).isEqualTo(id);
    }

    @Test
    void rejectsOtherUuidVersions() {
        UUID version4 = UUID.fromString("3b241101-e2bb-4255-8caf-4136c566a962");

        assertThatThrownBy(() -> new RecordId(version4))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("version 7");
    }

    @Test
    void rejectsTimesThatDoNotFit() {
        PhysicalClock before1970 = () -> -1L;
        PhysicalClock tooLate = () -> 1L << 48;

        assertThatThrownBy(() -> RecordId.generate(before1970, new Random(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RecordId.generate(tooLate, new Random(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAMissingValue() {
        assertThatThrownBy(() -> new RecordId(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> RecordId.parse(null)).isInstanceOf(NullPointerException.class);
    }
}
