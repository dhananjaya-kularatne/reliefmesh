package io.reliefmesh.hub.core;

import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** {@link Storage} in memory, for tests and the simulation. Not thread-safe. */
public final class InMemoryStorage implements Storage {

    private final Map<RecordId, StoredRecord> records = new HashMap<>();
    private final NavigableMap<Long, RecordId> byPosition = new TreeMap<>();
    private long lastPosition;

    @Override
    public void merge(List<ReliefRecord> changes) {
        Objects.requireNonNull(changes, "changes");

        // Merge everything first, so a bad change throws before anything is stored.
        Map<RecordId, ReliefRecord> merged = new LinkedHashMap<>();
        for (ReliefRecord change : changes) {
            Objects.requireNonNull(change, "change");
            ReliefRecord current = merged.containsKey(change.id())
                    ? merged.get(change.id())
                    : get(change.id()).orElse(null);
            merged.put(change.id(), current == null ? change : current.merge(change));
        }

        for (ReliefRecord record : merged.values()) {
            StoredRecord old = records.get(record.id());
            if (old != null && old.record().equals(record)) {
                continue;
            }
            if (old != null) {
                byPosition.remove(old.position());
            }
            lastPosition++;
            records.put(record.id(), new StoredRecord(record, lastPosition));
            byPosition.put(lastPosition, record.id());
        }
    }

    @Override
    public Optional<ReliefRecord> get(RecordId id) {
        StoredRecord stored = records.get(Objects.requireNonNull(id, "id"));
        return stored == null ? Optional.empty() : Optional.of(stored.record());
    }

    @Override
    public List<StoredRecord> changedAfter(long position, int limit, Set<RecordKind> kinds) {
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative: " + position);
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1: " + limit);
        }
        if (kinds.isEmpty()) {
            throw new IllegalArgumentException("kinds must not be empty");
        }
        List<StoredRecord> changed = new ArrayList<>();
        for (RecordId id : byPosition.tailMap(position, false).values()) {
            if (changed.size() == limit) {
                break;
            }
            StoredRecord stored = records.get(id);
            if (kinds.contains(stored.record().kind())) {
                changed.add(stored);
            }
        }
        return List.copyOf(changed);
    }

    @Override
    public long lastPosition() {
        return lastPosition;
    }
}
