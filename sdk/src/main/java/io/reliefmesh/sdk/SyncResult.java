package io.reliefmesh.sdk;

/** What one sync did: changes sent and records received. */
public record SyncResult(int pushed, int pulled) {

    public SyncResult {
        if (pushed < 0 || pulled < 0) {
            throw new IllegalArgumentException("counts must not be negative: " + pushed + ", " + pulled);
        }
    }
}
