package io.reliefmesh.raft;

/**
 * How many ticks a follower waits before starting an election, and how often a leader sends
 * heartbeats. Each follower waits a random time between one and two election timeouts.
 */
public record RaftConfig(int electionTicks, int heartbeatTicks) {

    public RaftConfig {
        if (heartbeatTicks < 1) {
            throw new IllegalArgumentException("heartbeatTicks must be at least 1: " + heartbeatTicks);
        }
        if (electionTicks <= heartbeatTicks) {
            throw new IllegalArgumentException("electionTicks must be more than heartbeatTicks: "
                    + electionTicks + " <= " + heartbeatTicks);
        }
    }
}
