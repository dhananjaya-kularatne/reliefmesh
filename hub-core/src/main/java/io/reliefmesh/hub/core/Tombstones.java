package io.reliefmesh.hub.core;

import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.map.LwwMap;
import io.reliefmesh.crdt.register.LwwRegister;
import io.reliefmesh.model.ReliefRecord;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * A tombstone is a cleared field: it stays so an older write cannot bring the value back. Once
 * every hub holds it, a hub may remove it, and remembers only the newest timestamp it removed.
 */
public final class Tombstones {

    private Tombstones() {
    }

    /** Returns whether {@code record} has any cleared fields. */
    public static boolean any(ReliefRecord record) {
        return record.fields().fields().values().stream().anyMatch(register -> register.value().isEmpty());
    }

    /** Returns the newest timestamp of the record's cleared fields, or empty if it has none. */
    public static Optional<HlcTimestamp> newest(ReliefRecord record) {
        return record.fields().fields().values().stream()
                .filter(register -> register.value().isEmpty())
                .map(LwwRegister::timestamp)
                .max(HlcTimestamp::compareTo);
    }

    /** Returns the record without its cleared fields. */
    public static ReliefRecord removed(ReliefRecord record) {
        Map<String, LwwRegister<Optional<String>>> kept = new HashMap<>(record.fields().fields());
        kept.values().removeIf(register -> register.value().isEmpty());
        return new ReliefRecord(record.id(), record.kind(), new LwwMap<>(kept));
    }

    /**
     * Drops old fields that {@code current} has no entry for, as their tombstones may be gone.
     * Every hub held those tombstones, so only a device can still send an old value.
     */
    public static ReliefRecord admit(ReliefRecord change, ReliefRecord current, HlcTimestamp removedUpTo,
                                     Source source) {
        if (current == null || removedUpTo == null) {
            return change;
        }
        Map<String, LwwRegister<Optional<String>>> fields = new HashMap<>(change.fields().fields());
        Map<String, LwwRegister<Optional<String>>> known = current.fields().fields();
        fields.entrySet().removeIf(field -> !known.containsKey(field.getKey())
                && !field.getValue().timestamp().isAfter(removedUpTo)
                && (source == Source.DEVICE || field.getValue().value().isEmpty()));
        return new ReliefRecord(change.id(), change.kind(), new LwwMap<>(fields));
    }
}
