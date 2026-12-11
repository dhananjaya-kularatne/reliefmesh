package io.reliefmesh.sdk;

import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/** {@link LocalStore} in memory, for tests and the simulator. Nothing survives a restart. */
public final class InMemoryLocalStore implements LocalStore {

    private final NavigableMap<RecordId, ReliefRecord> records = new TreeMap<>();
    private final NavigableMap<Long, ReliefRecord> outbox = new TreeMap<>();
    private long lastSequence;
    private Cursor cursor;
    private HlcTimestamp lastIssued;

    @Override
    public void applyLocal(ReliefRecord change) {
        ReliefRecord merged = merged(Objects.requireNonNull(change, "change"));
        records.put(merged.id(), merged);
        lastSequence++;
        outbox.put(lastSequence, change);
        latestIn(change).ifPresent(latest -> {
            if (lastIssued == null || latest.isAfter(lastIssued)) {
                lastIssued = latest;
            }
        });
    }

    @Override
    public void applyPulled(List<ReliefRecord> pulled, Cursor cursor) {
        Objects.requireNonNull(pulled, "pulled");
        Objects.requireNonNull(cursor, "cursor");
        // Work out every merged record first, so a record that cannot be merged throws before
        // anything is stored.
        Map<RecordId, ReliefRecord> merged = new LinkedHashMap<>();
        for (ReliefRecord record : pulled) {
            ReliefRecord current = merged.containsKey(record.id()) ? merged.get(record.id()) : records.get(record.id());
            merged.put(record.id(), current == null ? record : current.merge(record));
        }
        records.putAll(merged);
        this.cursor = cursor;
    }

    private ReliefRecord merged(ReliefRecord change) {
        ReliefRecord current = records.get(change.id());
        return current == null ? change : current.merge(change);
    }

    static Optional<HlcTimestamp> latestIn(ReliefRecord change) {
        return change.fields().fields().values().stream()
                .map(register -> register.timestamp())
                .max(HlcTimestamp::compareTo);
    }

    @Override
    public Optional<ReliefRecord> get(RecordId id) {
        return Optional.ofNullable(records.get(Objects.requireNonNull(id, "id")));
    }

    @Override
    public List<ReliefRecord> records() {
        return List.copyOf(records.values());
    }

    @Override
    public List<OutboxEntry> outbox(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1: " + limit);
        }
        List<OutboxEntry> entries = new ArrayList<>();
        for (Map.Entry<Long, ReliefRecord> entry : outbox.entrySet()) {
            if (entries.size() == limit) {
                break;
            }
            entries.add(new OutboxEntry(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(entries);
    }

    @Override
    public int outboxSize() {
        return outbox.size();
    }

    @Override
    public void acknowledge(long sequence) {
        outbox.headMap(sequence, true).clear();
    }

    @Override
    public Optional<Cursor> cursor() {
        return Optional.ofNullable(cursor);
    }

    @Override
    public Optional<HlcTimestamp> lastIssued() {
        return Optional.ofNullable(lastIssued);
    }

    @Override
    public void close() {
    }
}
