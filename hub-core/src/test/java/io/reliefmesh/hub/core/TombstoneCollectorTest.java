package io.reliefmesh.hub.core;

import static io.reliefmesh.hub.core.TestRecords.NIMALI;
import static io.reliefmesh.hub.core.TestRecords.at;
import static io.reliefmesh.hub.core.TestRecords.id;
import static io.reliefmesh.hub.core.TestRecords.rescue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.model.ReliefRecord;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class TombstoneCollectorTest {

    private static final Duration HORIZON = Duration.ofMillis(1_000);

    private final AtomicLong now = new AtomicLong(10_000);
    private final District colombo = new District("hub-colombo");
    private final District gampaha = new District("hub-gampaha");

    private final class District {

        final ReplicaId id;
        final InMemoryStorage storage = new InMemoryStorage(now::get);
        final Hub hub;
        final PeerSync sync;

        District(String id) {
            this.id = ReplicaId.of(id);
            this.hub = new Hub(this.id, storage);
            this.sync = new PeerSync(this.id, storage, new InMemoryPeerCursors());
        }

        void pullFrom(District peer) {
            sync.catchUp(peer.id, PeerLink.to(peer.hub, peer.sync));
        }

        TombstoneCollector collector(District... others) {
            Set<ReplicaId> region = new HashSet<>(Set.of(id));
            for (District other : others) {
                region.add(other.id);
            }
            return new TombstoneCollector(sync, storage, region, HORIZON, now::get);
        }

        boolean hasTombstone() {
            return storage.get(id(1)).orElseThrow().fields().fields().containsKey("people");
        }
    }

    private static ReliefRecord cleared() {
        return rescue(1).clearDelta("people", at(2_000, NIMALI));
    }

    @Test
    void waitsUntilTheOtherHubsHoldTheTombstone() {
        colombo.storage.merge(List.of(rescue(1), cleared()));
        now.addAndGet(5_000);
        TombstoneCollector collector = colombo.collector(gampaha);

        assertThat(collector.collect()).isZero();

        gampaha.pullFrom(colombo);
        assertThat(collector.collect()).as("colombo has not heard back yet").isZero();

        colombo.pullFrom(gampaha);
        assertThat(collector.collect()).isEqualTo(1);
        assertThat(colombo.hasTombstone()).isFalse();
        assertThat(gampaha.hasTombstone()).isTrue();
    }

    @Test
    void waitsUntilTheRecordHasBeenUnchangedForTheHorizon() {
        colombo.storage.merge(List.of(rescue(1), cleared()));
        TombstoneCollector collector = colombo.collector();

        now.addAndGet(HORIZON.toMillis());
        assertThat(collector.collect()).isZero();

        now.incrementAndGet();
        assertThat(collector.collect()).isEqualTo(1);
    }

    @Test
    void theTombstoneComingBackFromANeighbourChangesNothing() {
        colombo.storage.merge(List.of(rescue(1), cleared()));
        gampaha.pullFrom(colombo);
        colombo.pullFrom(gampaha);
        now.addAndGet(5_000);
        colombo.collector(gampaha).collect();

        gampaha.storage.merge(List.of(rescue(1).setDelta("situation", "roof", at(3_000, NIMALI))));
        colombo.pullFrom(gampaha);

        assertThat(colombo.hasTombstone()).isFalse();
        assertThat(colombo.storage.get(id(1)).orElseThrow().values())
                .isEqualTo(gampaha.storage.get(id(1)).orElseThrow().values());
    }

    @Test
    void cleansEveryRecordEvenBeyondOneBatch() {
        List<ReliefRecord> records = new ArrayList<>();
        for (int seed = 1; seed <= TombstoneCollector.BATCH + 1; seed++) {
            records.add(rescue(seed).clearDelta("people", at(2_000, NIMALI)));
        }
        colombo.storage.merge(records);
        now.addAndGet(5_000);

        assertThat(colombo.collector().collect()).isEqualTo(TombstoneCollector.BATCH + 1);
    }

    @Test
    void theRegionMustIncludeThisHub() {
        assertThatIllegalArgumentException().isThrownBy(() -> new TombstoneCollector(
                colombo.sync, colombo.storage, Set.of(gampaha.id), HORIZON, now::get));
    }
}
