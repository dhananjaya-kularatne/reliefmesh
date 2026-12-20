package io.reliefmesh.simulator;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class ScenarioTest {

    @Test
    void rejectsAnEmptyDistrictOrRun() {
        assertThatIllegalArgumentException().isThrownBy(() -> Scenario.district(0, 10, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> Scenario.district(10, 0, 1));
    }

    @Test
    void rejectsChancesOutsideZeroToOne() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Scenario(1, 1, 1.5, 0, 0, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scenario(1, 1, 0, -0.1, 0, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Scenario(1, 1, 0, 0, Double.NaN, 1));
    }
}
