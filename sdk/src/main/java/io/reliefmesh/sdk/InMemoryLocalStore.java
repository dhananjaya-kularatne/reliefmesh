package io.reliefmesh.sdk;

import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.model.Priority;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** {@link LocalStore} in memory, for tests and the simulator. Nothing survives a restart. */
public final class InMemoryLocalStore implements LocalStore {

    private final NavigableMap<RecordId, ReliefRecord> records = new TreeMap<>();
    private final NavigableMap<Long, ReliefRecord> outbox = new TreeMap<>();
    private long lastSequence;
    private final Map<Priority, Cursor> cursors = new EnumMap<>(Priority.class);
    private HlcTimestamp lastIssued;
    private Long lastPulled;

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
    public void applyPulled(Priority priority, List<ReliefRecord> pulled, Cursor cursor) {
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(pulled, "pulled");
        Objects.requireNonNull(cursor, "cursor");
        // Merge everything first, so a bad record throws before anything is stored.
        Map<RecordId, ReliefRecord> merged = new LinkedHashMap<>();
        for (ReliefRecord record : pulled) {
            ReliefRecord current = merged.containsKey(record.id()) ? merged.get(record.id()) : records.get(record.id());
            merged.put(record.id(), current == null ? record : current.merge(record));
        }
        records.putAll(merged);
        cursors.put(priority, cursor);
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
        return outbox.entrySet().stream()
                .map(entry -> new OutboxEntry(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing((OutboxEntry entry) -> entry.change().kind().priority())
                        .thenComparingLong(OutboxEntry::sequence))
                .limit(limit)
                .toList();
    }

    @Override
    public int outboxSize() {
        return outbox.size();
    }

    @Override
    public void acknowledge(Collection<Long> sequences) {
        outbox.keySet().removeAll(Set.copyOf(sequences));
    }

    @Override
    public Optional<Cursor> cursor(Priority priority) {
        return Optional.ofNullable(cursors.get(Objects.requireNonNull(priority, "priority")));
    }

    @Override
    public Optional<Long> lastPulled() {
        return Optional.ofNullable(lastPulled);
    }

    @Override
    public void pulled(long startedAt) {
        lastPulled = startedAt;
    }

    @Override
    public void reset(long startedAt) {
        records.clear();
        cursors.clear();
        outbox.values().forEach(change -> records.put(change.id(), merged(change)));
        lastPulled = startedAt;
    }

    @Override
    public Optional<HlcTimestamp> lastIssued() {
        return Optional.ofNullable(lastIssued);
    }

    @Override
    public void close() {
    }
}
