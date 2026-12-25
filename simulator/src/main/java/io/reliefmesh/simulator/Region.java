package io.reliefmesh.simulator;

import java.util.Objects;

/**
 * Districts in a line, each like {@code district}, whose hubs are linked to their neighbours. Each
 * minute a link that is up may go down, and one that is down may come back.
 */
public record Region(int districts, Scenario district, double linkDownChance, double linkUpChance) {

    public Region {
        if (districts < 1) {
            throw new IllegalArgumentException("districts must be at least 1: " + districts);
        }
        Objects.requireNonNull(district, "district");
        Scenario.requireChance("linkDownChance", linkDownChance);
        Scenario.requireChance("linkUpChance", linkUpChance);
    }

    /** Districts whose links between hubs are up a bit over a third of the time. */
    public static Region line(int districts, Scenario district) {
        return new Region(districts, district, 0.05, 0.03);
    }
}
