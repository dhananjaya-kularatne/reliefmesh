package io.reliefmesh.simulator;

/** What the phones did, and whether each ended with the hub's records. Same seed, same outcome. */
public record Outcome(int districts, int phones, int minutes, int recordsCreated, int changes, int syncs,
                      int recordsAtHub, int largestOutbox, double signalShare, double linkShare, boolean converged) {
}
