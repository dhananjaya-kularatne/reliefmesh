package io.reliefmesh.sdk;

/**
 * What one sync did.
 *
 * @param pushed how many changes the hub confirmed
 * @param pulled how many records the device received
 */
public record SyncResult(int pushed, int pulled) {

    public SyncResult {
        if (pushed < 0 || pulled < 0) {
            throw new IllegalArgumentException("counts must not be negative: " + pushed + ", " + pulled);
        }
    }
}
