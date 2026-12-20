package io.reliefmesh.simulator;

/**
 * The settings of one simulated run. Chances apply to each phone once per simulated minute; the
 * same seed always replays the same run.
 */
public record Scenario(int phones, int minutes, double loseSignalChance, double regainSignalChance,
                       double changeChance, long seed) {

    public Scenario {
        if (phones < 1) {
            throw new IllegalArgumentException("phones must be at least 1: " + phones);
        }
        if (minutes < 1) {
            throw new IllegalArgumentException("minutes must be at least 1: " + minutes);
        }
        requireChance("loseSignalChance", loseSignalChance);
        requireChance("regainSignalChance", regainSignalChance);
        requireChance("changeChance", changeChance);
    }

    /** A district after a disaster: phones have signal about a third of the time. */
    public static Scenario district(int phones, int minutes, long seed) {
        return new Scenario(phones, minutes, 0.10, 0.05, 0.05, seed);
    }

    private static void requireChance(String name, double chance) {
        if (!(chance >= 0 && chance <= 1)) {
            throw new IllegalArgumentException(name + " must be from 0 to 1: " + chance);
        }
    }
}
