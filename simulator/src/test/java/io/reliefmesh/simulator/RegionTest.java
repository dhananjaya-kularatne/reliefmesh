package io.reliefmesh.simulator;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;

class RegionTest {

    private static final Scenario DISTRICT = Scenario.district(10, 10, 1);

    @Test
    void needsAtLeastOneDistrict() {
        assertThatIllegalArgumentException().isThrownBy(() -> Region.line(0, DISTRICT));
        assertThatNullPointerException().isThrownBy(() -> Region.line(2, null));
    }

    @Test
    void rejectsLinkChancesOutsideZeroToOne() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Region(2, DISTRICT, 2, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new Region(2, DISTRICT, 0, -1));
    }
}
