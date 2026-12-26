package io.reliefmesh.hub.core;

import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.clock.PhysicalClock;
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

    // changedAt: when the record last changed here. removedUpTo: newest tombstone removed, or null.
    private record Entry(ReliefRecord record, long position, long changedAt, HlcTimestamp removedUpTo) {
    }

    private final PhysicalClock clock;
    private final Map<RecordId, Entry> records = new HashMap<>();
    private final NavigableMap<Long, RecordId> byPosition = new TreeMap<>();
    private long lastPosition;

    public InMemoryStorage() {
        this(PhysicalClock.system());
    }

    /** Uses {@code clock} to note when each record changed. */
    public InMemoryStorage(PhysicalClock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public void merge(List<ReliefRecord> changes, Source source) {
        Objects.requireNonNull(changes, "changes");
        Objects.requireNonNull(source, "source");

        // Merge everything first, so a bad change throws before anything is stored.
        Map<RecordId, ReliefRecord> merged = new LinkedHashMap<>();
        for (ReliefRecord change : changes) {
            Objects.requireNonNull(change, "change");
            Entry stored = records.get(change.id());
            ReliefRecord current = merged.containsKey(change.id())
                    ? merged.get(change.id())
                    : stored == null ? null : stored.record();
            HlcTimestamp removedUpTo = stored == null ? null : stored.removedUpTo();
            ReliefRecord admitted = Tombstones.admit(change, current, removedUpTo, source);
            merged.put(change.id(), current == null ? admitted : current.merge(admitted));
        }

        for (ReliefRecord record : merged.values()) {
            Entry old = records.get(record.id());
            if (old != null && old.record().equals(record)) {
                continue;
            }
            if (old != null) {
                byPosition.remove(old.position());
            }
            lastPosition++;
            records.put(record.id(), new Entry(record, lastPosition, clock.currentTimeMillis(),
                    old == null ? null : old.removedUpTo()));
            byPosition.put(lastPosition, record.id());
        }
    }

    @Override
    public Optional<ReliefRecord> get(RecordId id) {
        Entry stored = records.get(Objects.requireNonNull(id, "id"));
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
            Entry stored = records.get(id);
            if (kinds.contains(stored.record().kind())) {
                changed.add(new StoredRecord(stored.record(), stored.position()));
            }
        }
        return List.copyOf(changed);
    }

    @Override
    public long lastPosition() {
        return lastPosition;
    }

    @Override
    public int removeTombstones(long position, long changedBefore, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1: " + limit);
        }
        int removed = 0;
        for (RecordId id : byPosition.headMap(position, true).values()) {
            if (removed == limit) {
                break;
            }
            Entry stored = records.get(id);
            Optional<HlcTimestamp> newest = Tombstones.newest(stored.record());
            if (stored.changedAt() < changedBefore && newest.isPresent()) {
                HlcTimestamp upTo = stored.removedUpTo() == null || newest.get().isAfter(stored.removedUpTo())
                        ? newest.get()
                        : stored.removedUpTo();
                records.put(id, new Entry(Tombstones.removed(stored.record()), stored.position(),
                        stored.changedAt(), upTo));
                removed++;
            }
        }
        return removed;
    }
}
