package io.reliefmesh.hub.core;

/** Where merged changes come from, which decides what a record with removed tombstones ignores. */
public enum Source {

    /** A device's own changes, which may have waited offline for weeks. */
    DEVICE,

    /** Records from another hub, which already applied the same rules. */
    HUB
}
