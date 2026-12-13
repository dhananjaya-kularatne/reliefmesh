package io.reliefmesh.sdk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class BatchSizeTest {

    private final BatchSize size = new BatchSize(1_000);

    @Test
    void startsAtTheMaximum() {
        assertThat(size.current()).isEqualTo(1_000);
    }

    @Test
    void halvesAfterEachFailureDownToOne() {
        size.failed();
        assertThat(size.current()).isEqualTo(500);
        size.failed();
        assertThat(size.current()).isEqualTo(250);

        for (int i = 0; i < 20; i++) {
            size.failed();
        }
        assertThat(size.current()).isEqualTo(1);
    }

    @Test
    void growsByAQuarterAfterEachSuccessUpToTheMaximum() {
        size.failed();
        size.failed();
        size.succeeded();
        assertThat(size.current()).isEqualTo(312);

        for (int i = 0; i < 20; i++) {
            size.succeeded();
        }
        assertThat(size.current()).isEqualTo(1_000);
    }

    @Test
    void growsFromOne() {
        for (int i = 0; i < 20; i++) {
            size.failed();
        }
        size.succeeded();
        assertThat(size.current()).isEqualTo(2);
    }

    @Test
    void rejectsAMaximumBelowOne() {
        assertThatThrownBy(() -> new BatchSize(0)).isInstanceOf(IllegalArgumentException.class);
    }
}
