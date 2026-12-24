package io.reliefmesh.hub.core;

import static io.reliefmesh.hub.core.TestRecords.KAMAL;
import static io.reliefmesh.hub.core.TestRecords.NIMALI;
import static io.reliefmesh.hub.core.TestRecords.at;
import static io.reliefmesh.hub.core.TestRecords.rescue;
import static io.reliefmesh.hub.core.TestRecords.supply;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PeerSyncTest {

    private final District colombo = new District("hub-colombo");
    private final District gampaha = new District("hub-gampaha");
    private final District kandy = new District("hub-kandy");

    /** One district's hub: its records, its cursors for neighbours, and how it pulls from them. */
    private static final class District {

        final ReplicaId id;
        final InMemoryStorage storage = new InMemoryStorage();
        final InMemoryPeerCursors cursors = new InMemoryPeerCursors();
        final Hub hub;
        final PeerSync sync;

        District(String id) {
            this.id = ReplicaId.of(id);
            this.hub = new Hub(this.id, storage);
            this.sync = new PeerSync(this.id, storage, cursors);
        }

        int pullFrom(District peer) {
            return sync.catchUp(peer.id, peer.hub::pull);
        }

        List<ReliefRecord> records() {
            return storage.changedAfter(0, Integer.MAX_VALUE).stream().map(StoredRecord::record).toList();
        }
    }

    @Test
    void aRecordAtOneHubReachesItsNeighbour() {
        colombo.storage.merge(List.of(rescue(1)));

        assertThat(gampaha.pullFrom(colombo)).isEqualTo(1);

        assertThat(gampaha.storage.get(rescue(1).id())).contains(rescue(1));
    }

    @Test
    void pullingAgainBringsOnlyWhatIsNew() {
        colombo.storage.merge(List.of(rescue(1)));
        gampaha.pullFrom(colombo);

        assertThat(gampaha.pullFrom(colombo)).isZero();

        colombo.storage.merge(List.of(supply(2)));
        assertThat(gampaha.pullFrom(colombo)).isEqualTo(1);
    }

    @Test
    void recordsDoNotBounceBackBetweenTwoHubs() {
        colombo.storage.merge(List.of(rescue(1)));
        gampaha.pullFrom(colombo);

        // Colombo gets its own record back, unchanged, so it gives it no new position.
        gampaha.pullFrom(colombo);
        colombo.pullFrom(gampaha);
        assertThat(colombo.storage.lastPosition()).isEqualTo(1);

        assertThat(gampaha.pullFrom(colombo)).isZero();
    }

    @Test
    void changesTravelAlongAChainOfHubs() {
        colombo.storage.merge(List.of(rescue(1)));

        gampaha.pullFrom(colombo);
        kandy.pullFrom(gampaha);

        assertThat(kandy.storage.get(rescue(1).id())).contains(rescue(1));
    }

    @Test
    void editsMadeAtBothHubsWhileApartMergeTheSameWay() {
        ReliefRecord request = rescue(1);
        colombo.storage.merge(List.of(request));
        gampaha.pullFrom(colombo);

        // The link is down. Each district updates the same request.
        colombo.storage.merge(List.of(request.setDelta("status", "boat sent", at(2_000, KAMAL))));
        gampaha.storage.merge(List.of(request.setDelta("status", "rescued", at(3_000, NIMALI)),
                request.setDelta("people", "6", at(3_000, NIMALI))));

        colombo.pullFrom(gampaha);
        gampaha.pullFrom(colombo);

        assertThat(colombo.records()).isEqualTo(gampaha.records());
        ReliefRecord merged = colombo.storage.get(request.id()).orElseThrow();
        assertThat(merged.get("status")).contains("rescued");
        assertThat(merged.get("people")).contains("6");
    }

    @Test
    void aLongSeparationCatchesUpInPages() {
        List<ReliefRecord> needs = new ArrayList<>();
        for (int i = 0; i < 2_500; i++) {
            needs.add(supply(i));
        }
        colombo.storage.merge(needs);
        AtomicInteger pages = new AtomicInteger();

        int received = gampaha.sync.catchUp(colombo.id, request -> {
            pages.incrementAndGet();
            return colombo.hub.pull(request);
        });

        assertThat(received).isEqualTo(2_500);
        assertThat(pages).hasValue(3);
        assertThat(gampaha.records()).hasSize(2_500);
    }

    @Test
    void storageWorkCanRunOnTheHubsOwnThread() throws InterruptedException {
        colombo.storage.merge(List.of(rescue(1), supply(2)));
        ExecutorService hubThread = Executors.newSingleThreadExecutor();
        Set<String> storageThreads = ConcurrentHashMap.newKeySet();
        Set<String> networkThreads = ConcurrentHashMap.newKeySet();
        Executor recording = work -> hubThread.execute(() -> {
            storageThreads.add(Thread.currentThread().getName());
            work.run();
        });

        int received = gampaha.sync.catchUp(colombo.id, request -> {
            networkThreads.add(Thread.currentThread().getName());
            return colombo.hub.pull(new PullRequest(request.after(), 1, request.kinds()));
        }, recording);

        hubThread.shutdown();
        assertThat(received).isEqualTo(2);
        assertThat(gampaha.records()).hasSize(2);
        assertThat(storageThreads).hasSize(1).doesNotContainAnyElementsOf(networkThreads);
    }

    @Test
    void aFailureOnTheHubsThreadReachesTheCaller() {
        kandy.storage.merge(List.of(rescue(1)));
        ExecutorService hubThread = Executors.newSingleThreadExecutor();

        assertThatIllegalStateException()
                .isThrownBy(() -> gampaha.sync.catchUp(colombo.id, kandy.hub::pull, hubThread))
                .withMessage("asked hub-colombo but hub-kandy answered");
        hubThread.shutdown();
    }

    @Test
    void anAnswerFromTheWrongHubIsRejected() {
        kandy.storage.merge(List.of(rescue(1)));

        // The address configured for Colombo actually reaches Kandy.
        assertThatIllegalStateException().isThrownBy(() -> gampaha.sync.catchUp(colombo.id, kandy.hub::pull))
                .withMessage("asked hub-colombo but hub-kandy answered");

        assertThat(gampaha.records()).isEmpty();
        assertThat(gampaha.cursors.get(colombo.id)).isEmpty();
    }

    @Test
    void aPeerThatSaysMoreWithoutMovingOnIsNotPulledForever() {
        colombo.storage.merge(List.of(rescue(1), supply(2)));
        PullResponse stuck = colombo.hub.pull(PullRequest.first(1));

        assertThatIllegalStateException().isThrownBy(() -> gampaha.sync.catchUp(colombo.id, request -> stuck))
                .withMessage("hub-colombo has more to send but did not move on");
    }

    @Test
    void aHubCannotPullFromItself() {
        assertThatIllegalArgumentException().isThrownBy(() -> colombo.pullFrom(colombo))
                .withMessage("a hub cannot pull from itself: hub-colombo");
    }
}
