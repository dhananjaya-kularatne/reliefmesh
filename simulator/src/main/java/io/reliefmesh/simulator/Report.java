package io.reliefmesh.simulator;

/** What a simulated run did, and whether every phone ended with exactly the hub's records. */
public record Report(int phones, int minutes, int recordsCreated, int changes, int syncs, int recordsAtHub,
                     int largestOutbox, double signalShare, boolean converged) {
}
