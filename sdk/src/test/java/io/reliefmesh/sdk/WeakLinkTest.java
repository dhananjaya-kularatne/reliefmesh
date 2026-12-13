package io.reliefmesh.sdk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.InMemoryStorage;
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

/** Syncing over a link too weak for big messages, and over one that is down. */
class WeakLinkTest {

    private final AtomicLong time = new AtomicLong(1_764_547_200_000L);
    private final DirectTransport hub = new DirectTransport(new Hub(ReplicaId.of("hub-kaduwela"), new InMemoryStorage()));

    private Device device(String id, long seed) {
        return new Device(ReplicaId.of(id), new InMemoryLocalStore(), time::get, new Random(seed), Duration.ofMinutes(1));
    }

    /** Drops every message carrying more than 100 records, like a link that times out on big ones. */
    private static final class WeakLink implements SyncTransport {

        private final SyncTransport hub;
        int failures;
        int largestDelivered;

        WeakLink(SyncTransport hub) {
            this.hub = hub;
        }

        @Override
        public PushResponse push(PushRequest request) {
            check(request.changes().size());
            return hub.push(request);
        }

        @Override
        public PullResponse pull(PullRequest request) {
            PullResponse response = hub.pull(request);
            check(response.records().size());
            return response;
        }

        private void check(int records) {
            if (records > 100) {
                failures++;
                throw new UncheckedIOException(new IOException("timed out"));
            }
            largestDelivered = Math.max(largestDelivered, records);
        }
    }

    @Test
    void aWeakLinkStillCarriesEverythingInOneSync() {
        Device kamal = device("phone-kamal", 1);
        for (int i = 0; i < 1_000; i++) {
            kamal.create(RecordKind.SUPPLY_NEED, Map.of("quantity", Integer.toString(i)));
        }
        WeakLink kamals = new WeakLink(hub);
        WeakLink nimalis = new WeakLink(hub);
        Device nimali = device("phone-nimali", 2);

        assertThat(kamal.sync(kamals).pushed()).isEqualTo(1_000);
        assertThat(nimali.sync(nimalis).pulled()).isEqualTo(1_000);

        assertThat(nimali.records()).isEqualTo(kamal.records());
        assertThat(kamal.pendingChanges()).isZero();
        assertThat(kamals.failures).isPositive();
        assertThat(kamals.largestDelivered).isLessThanOrEqualTo(100);
    }

    @Test
    void theSmallerSizeIsKeptForTheNextSync() {
        Device kamal = device("phone-kamal", 1);
        for (int i = 0; i < 1_000; i++) {
            kamal.create(RecordKind.SUPPLY_NEED, Map.of("quantity", Integer.toString(i)));
        }
        WeakLink link = new WeakLink(hub);
        kamal.sync(link);
        int failuresBefore = link.failures;

        kamal.create(RecordKind.SUPPLY_NEED, Map.of("quantity", "1"));
        kamal.sync(link);

        assertThat(link.failures - failuresBefore).isLessThanOrEqualTo(1);
    }

    @Test
    void aSyncGivesUpAfterFiveFailuresInARow() {
        Device kamal = device("phone-kamal", 1);
        kamal.create(RecordKind.RESCUE_REQUEST, Map.of("people", "4"));
        int[] calls = {0};
        SyncTransport down = new SyncTransport() {
            @Override
            public PushResponse push(PushRequest request) {
                calls[0]++;
                throw new UncheckedIOException(new IOException("no signal"));
            }

            @Override
            public PullResponse pull(PullRequest request) {
                throw new AssertionError("a sync that cannot push does not pull");
            }
        };

        assertThatThrownBy(() -> kamal.sync(down)).isInstanceOf(UncheckedIOException.class);
        assertThat(calls[0]).isEqualTo(Device.MAX_FAILURES_IN_A_ROW);
        assertThat(kamal.pendingChanges()).isEqualTo(1);
    }
}
