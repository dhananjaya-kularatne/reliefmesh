package io.reliefmesh.simulator;

/** What a simulated run did, and how the hub coped with it. */
public record Report(Outcome outcome, Load load) {
}
