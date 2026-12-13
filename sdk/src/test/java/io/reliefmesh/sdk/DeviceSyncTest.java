package io.reliefmesh.sdk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.InMemoryStorage;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class DeviceSyncTest {

    private static final Duration MAX_DRIFT = Duration.ofMinutes(1);
    private static final long START = 1_764_547_200_000L;

    private final InMemoryStorage storage = new InMemoryStorage();
    private final Hub hub = new Hub(ReplicaId.of("hub-kaduwela"), storage);
    private final DirectTransport transport = new DirectTransport(hub);

    private final AtomicLong kamalTime = new AtomicLong(START);
    private final AtomicLong nimaliTime = new AtomicLong(START);
    private final Device kamal = device("phone-kamal", kamalTime, 1);
    private final Device nimali = device("phone-nimali", nimaliTime, 2);

    private static Device device(String id, AtomicLong time, long seed) {
        return new Device(ReplicaId.of(id), new InMemoryLocalStore(), time::get, new Random(seed), MAX_DRIFT);
    }

    @Test
    void aRecordCreatedOfflineReachesAnotherDevice() {
        RecordId id = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("location", "Kaduwela", "people", "4"));

        SyncResult kamalSync = kamal.sync(transport);
        SyncResult nimaliSync = nimali.sync(transport);

        // Kamal also receives his own record back: the hub cannot tell who already has it.
        assertThat(kamalSync).isEqualTo(new SyncResult(1, 1));
        assertThat(nimaliSync).isEqualTo(new SyncResult(0, 1));
        assertThat(kamal.pendingChanges()).isZero();
        assertThat(nimali.get(id)).isEqualTo(kamal.get(id));
    }

    @Test
    void theNextSyncSendsAndReceivesOnlyWhatIsNew() {
        kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(transport);
        nimali.sync(transport);

        assertThat(nimali.sync(transport)).isEqualTo(new SyncResult(0, 0));

        kamal.create(RecordKind.SUPPLY_NEED, Map.of("item", "water"));
        kamal.sync(transport);

        assertThat(nimali.sync(transport)).isEqualTo(new SyncResult(0, 1));
        assertThat(nimali.records()).hasSize(2);
    }

    @Test
    void manyChangesTravelInBatches() {
        for (int i = 0; i < 2_500; i++) {
            kamal.create(RecordKind.SUPPLY_NEED, Map.of("quantity", Integer.toString(i)));
        }

        kamal.sync(transport);
        int kamalPushes = transport.pushes.size();
        int kamalPulls = transport.pulls.size();
        SyncResult nimaliSync = nimali.sync(transport);

        assertThat(kamalPushes).isEqualTo(3);
        // One empty page of urgent kinds, then three pages of supply needs.
        assertThat(kamalPulls).isEqualTo(4);
        assertThat(nimaliSync).isEqualTo(new SyncResult(0, 2_500));
        assertThat(nimali.records()).isEqualTo(kamal.records());
    }

    @Test
    void urgentChangesAreSentFirst() {
        for (int i = 0; i < 1_000; i++) {
            kamal.create(RecordKind.SUPPLY_NEED, Map.of("quantity", Integer.toString(i)));
        }
        RecordId rescue = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));

        kamal.sync(transport);

        assertThat(transport.pushes.getFirst().changes().getFirst().id()).isEqualTo(rescue);
    }

    @Test
    void withAShortSignalUrgentRecordsArriveFirst() {
        RecordId supply = kamal.create(RecordKind.SUPPLY_NEED, Map.of("item", "water"));
        RecordId rescue = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(transport);
        SyncTransport signalLostAfterOnePull = new SyncTransport() {
            private boolean pulledOnce;

            @Override
            public PushResponse push(PushRequest request) {
                return transport.push(request);
            }

            @Override
            public PullResponse pull(PullRequest request) {
                if (pulledOnce) {
                    throw new UncheckedIOException(new IOException("signal lost"));
                }
                pulledOnce = true;
                return transport.pull(request);
            }
        };

        assertThatThrownBy(() -> nimali.sync(signalLostAfterOnePull)).isInstanceOf(UncheckedIOException.class);
        assertThat(nimali.get(rescue)).isPresent();
        assertThat(nimali.get(supply)).isEmpty();

        assertThat(nimali.sync(transport).pulled()).isEqualTo(1);
        assertThat(nimali.get(supply)).isPresent();
    }

    @Test
    void aLostAnswerKeepsTheChangesUntilTheNextSync() {
        RecordId id = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        SyncTransport answerLost = new SyncTransport() {
            @Override
            public PushResponse push(PushRequest request) {
                transport.push(request);
                throw new UncheckedIOException(new IOException("answer lost on the way back"));
            }

            @Override
            public PullResponse pull(PullRequest request) {
                return transport.pull(request);
            }
        };

        assertThatThrownBy(() -> kamal.sync(answerLost)).isInstanceOf(UncheckedIOException.class);
        assertThat(kamal.pendingChanges()).isEqualTo(1);

        assertThat(kamal.sync(transport).pushed()).isEqualTo(1);
        assertThat(kamal.pendingChanges()).isZero();
        assertThat(storage.lastPosition()).isEqualTo(1);
        assertThat(storage.get(id)).isEqualTo(kamal.get(id));
    }

    @Test
    void aChangeMadeAfterSeeingAnotherWinsEvenWithAClockBehind() {
        nimaliTime.addAndGet(-30_000);
        RecordId id = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(transport);
        nimali.sync(transport);

        nimali.set(id, "people", "6");
        nimali.sync(transport);
        kamal.sync(transport);

        assertThat(kamal.get(id).orElseThrow().get("people")).contains("6");
        assertThat(nimali.get(id).orElseThrow().get("people")).contains("6");
    }

    @Test
    void aRecordFromAClockFarAheadIsStillReceived() {
        kamalTime.addAndGet(Duration.ofHours(1).toMillis());
        RecordId id = kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        kamal.sync(transport);

        nimali.sync(transport);

        assertThat(nimali.get(id)).isEqualTo(kamal.get(id));
    }

    @Test
    void refusesAHubThatDidNotStoreEverything() {
        kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        SyncTransport lying = new SyncTransport() {
            @Override
            public PushResponse push(PushRequest request) {
                return new PushResponse(0);
            }

            @Override
            public PullResponse pull(PullRequest request) {
                return transport.pull(request);
            }
        };

        assertThatThrownBy(() -> kamal.sync(lying)).isInstanceOf(IllegalStateException.class);
        assertThat(kamal.pendingChanges()).isEqualTo(1);
    }
}
