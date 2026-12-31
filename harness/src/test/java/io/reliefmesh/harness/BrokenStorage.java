package io.reliefmesh.harness;

import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.hub.core.InMemoryStorage;
import io.reliefmesh.hub.core.Source;
import io.reliefmesh.hub.core.Storage;
import io.reliefmesh.hub.core.StoredRecord;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Storage that can be told to forget everything or to silently ignore writes. */
final class BrokenStorage implements Storage {

    private final InMemoryStorage storage;
    boolean forgetting;
    boolean ignoringWrites;

    BrokenStorage(PhysicalClock clock) {
        this.storage = new InMemoryStorage(clock);
    }

    @Override
    public void merge(List<ReliefRecord> changes, Source source) {
        if (!ignoringWrites) {
            storage.merge(changes, source);
        }
    }

    @Override
    public Optional<ReliefRecord> get(RecordId id) {
        return forgetting ? Optional.empty() : storage.get(id);
    }

    @Override
    public List<StoredRecord> changedAfter(long position, int limit, Set<RecordKind> kinds) {
        return forgetting ? List.of() : storage.changedAfter(position, limit, kinds);
    }

    @Override
    public long lastPosition() {
        return storage.lastPosition();
    }

    @Override
    public int removeTombstones(long position, long changedBefore, int limit) {
        return storage.removeTombstones(position, changedBefore, limit);
    }
}
