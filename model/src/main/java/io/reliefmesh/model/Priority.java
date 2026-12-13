package io.reliefmesh.model;

import java.util.EnumSet;
import java.util.Set;

/** How soon a kind of record must travel. Sync sends {@link #URGENT} records before the rest. */
public enum Priority {

    /** About people in danger: sent first. */
    URGENT,

    /** Everything else. */
    ROUTINE;

    /** Returns the kinds of record with this priority. */
    public Set<RecordKind> kinds() {
        Set<RecordKind> kinds = EnumSet.noneOf(RecordKind.class);
        for (RecordKind kind : RecordKind.values()) {
            if (kind.priority() == this) {
                kinds.add(kind);
            }
        }
        return Set.copyOf(kinds);
    }
}
