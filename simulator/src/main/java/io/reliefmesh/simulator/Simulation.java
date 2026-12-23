package io.reliefmesh.simulator;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.hub.core.Hub;
import io.reliefmesh.hub.core.InMemoryStorage;
import io.reliefmesh.model.FieldType;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sdk.Device;
import io.reliefmesh.sdk.InMemoryLocalStore;
import io.reliefmesh.sdk.SyncTransport;
import io.reliefmesh.sync.PullRequest;
import io.reliefmesh.sync.PullResponse;
import io.reliefmesh.sync.PushRequest;
import io.reliefmesh.sync.PushResponse;
import io.reliefmesh.sync.SyncLimits;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Phones in one district going offline and online, changing records and syncing with a hub, on a
 * simulated clock. Phones sync at the same time, yet a seed always gives the same report.
 */
public final class Simulation {

    private static final long START = 1_764_547_200_000L;
    private static final Duration MAX_DRIFT = Duration.ofMinutes(1);
    private static final String[] WORDS = {
        "Kaduwela", "Kelaniya", "Biyagama", "Kolonnawa", "water", "rice", "blankets", "medicine",
        "open", "in progress", "done", "roof", "flooded road", "school hall"};

    private final Scenario scenario;
    private final SyncTransport hub;
    private final AtomicLong now = new AtomicLong(START);
    private final List<Phone> phones = new ArrayList<>();

    private int recordsCreated;
    private int changes;
    private int syncs;
    private int largestOutbox;
    private long minutesWithSignal;

    private final ConcurrentLinkedQueue<Long> callNanos = new ConcurrentLinkedQueue<>();
    private final AtomicInteger failedCalls = new AtomicInteger();
    private final AtomicInteger failedSyncs = new AtomicInteger();

    private Simulation(Scenario scenario, SyncTransport hub) {
        this.scenario = scenario;
        this.hub = hub;
        Random seeds = new Random(scenario.seed());
        for (int i = 1; i <= scenario.phones(); i++) {
            phones.add(new Phone(i, seeds.nextLong()));
        }
    }

    /** Runs {@code scenario} against a new in-memory hub. */
    public static Report run(Scenario scenario) {
        return run(scenario, new InMemoryHub());
    }

    /** Runs {@code scenario} against {@code hub}, then checks every phone has the hub's records. */
    public static Report run(Scenario scenario, SyncTransport hub) {
        return new Simulation(scenario, hub).run();
    }

    private Report run() {
        long started = System.nanoTime();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int minute = 0; minute < scenario.minutes(); minute++) {
                now.addAndGet(Duration.ofMinutes(1).toMillis());
                syncTogether(threads, phones.stream().filter(Phone::liveOneMinute).toList());
            }
            // The network comes back: everyone syncs, then again to receive the rest.
            syncTogether(threads, phones);
            syncTogether(threads, phones);
        }
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);
        List<ReliefRecord> atHub = recordsAtHub();
        boolean converged = phones.stream().allMatch(phone -> phone.device.pendingChanges() == 0
                && byId(phone.device.records()).equals(atHub));
        double signalShare = (double) minutesWithSignal / ((long) scenario.phones() * scenario.minutes());
        Outcome outcome = new Outcome(scenario.phones(), scenario.minutes(), recordsCreated, changes, syncs,
                atHub.size(), largestOutbox, signalShare, converged);
        long[] calls = callNanos.stream().mapToLong(Long::longValue).toArray();
        return new Report(outcome, Load.measure(elapsed, calls, failedCalls.get(), failedSyncs.get()));
    }

    /**
     * Syncs {@code syncing} at the same time, in one round: no phone receives until all have sent,
     * so what each phone receives does not depend on thread timing.
     */
    private void syncTogether(ExecutorService threads, List<Phone> syncing) {
        CountDownLatch everyoneSent = new CountDownLatch(syncing.size());
        List<Future<?>> running = syncing.stream()
                .<Future<?>>map(phone -> threads.submit(() -> phone.sync(everyoneSent)))
                .toList();
        syncs += syncing.size();
        for (Future<?> phone : running) {
            try {
                phone.get();
            } catch (ExecutionException e) {
                throw e.getCause() instanceof RuntimeException failure ? failure : new IllegalStateException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while phones were running", e);
            }
        }
    }

    /** Reads every record from the hub through the same transport the phones use. */
    private List<ReliefRecord> recordsAtHub() {
        Map<RecordId, ReliefRecord> records = new TreeMap<>();
        PullResponse page = hub.pull(PullRequest.first(SyncLimits.MAX_RECORDS_PER_MESSAGE));
        page.records().forEach(record -> records.put(record.id(), record));
        while (page.hasMore()) {
            page = hub.pull(PullRequest.after(page.cursor(), SyncLimits.MAX_RECORDS_PER_MESSAGE));
            page.records().forEach(record -> records.put(record.id(), record));
        }
        return List.copyOf(records.values());
    }

    private static List<ReliefRecord> byId(List<ReliefRecord> records) {
        return records.stream().sorted(Comparator.comparing(ReliefRecord::id)).toList();
    }

    /** A real {@link Device} with a clock a few seconds off and a signal that comes and goes. */
    private final class Phone {

        private final Random random;
        private final Device device;
        private final SyncTransport link = new RoundLink();
        private boolean hasSignal = true;
        private CountDownLatch everyoneSent;
        private boolean sent;

        Phone(int number, long seed) {
            random = new Random(seed);
            long skew = random.nextLong(-20_000, 20_001);
            device = new Device(ReplicaId.of("phone-%05d".formatted(number)), new InMemoryLocalStore(),
                    () -> now.get() + skew, new Random(random.nextLong()), MAX_DRIFT);
        }

        /** Moves the phone one minute on, and returns whether it syncs this minute. */
        boolean liveOneMinute() {
            hasSignal = hasSignal
                    ? random.nextDouble() >= scenario.loseSignalChance()
                    : random.nextDouble() < scenario.regainSignalChance();
            if (random.nextDouble() < scenario.changeChance()) {
                change();
            }
            largestOutbox = Math.max(largestOutbox, device.pendingChanges());
            if (!hasSignal) {
                return false;
            }
            minutesWithSignal++;
            // Sync when there is something to send, and now and then to receive.
            return device.pendingChanges() > 0 || random.nextDouble() < 0.2;
        }

        void change() {
            List<ReliefRecord> known = device.records();
            if (known.isEmpty() || random.nextDouble() < 0.3) {
                RecordKind kind = RecordKind.values()[random.nextInt(RecordKind.values().length)];
                Map<String, String> values = new HashMap<>();
                for (int i = random.nextInt(1, 4); i > 0; i--) {
                    String field = randomField(kind);
                    values.put(field, randomValue(kind.typeOf(field)));
                }
                device.create(kind, values);
                recordsCreated++;
            } else {
                // Records arrive from the hub in any order, so pick by ID.
                ReliefRecord record = byId(known).get(random.nextInt(known.size()));
                String field = randomField(record.kind());
                if (random.nextDouble() < 0.1) {
                    device.clear(record.id(), field);
                } else {
                    device.set(record.id(), field, randomValue(record.kind().typeOf(field)));
                }
            }
            changes++;
        }

        void sync(CountDownLatch round) {
            everyoneSent = round;
            sent = false;
            try {
                device.sync(link);
            } catch (RuntimeException e) {
                // The changes stay in the outbox for the next sync, as on a real phone.
                failedSyncs.incrementAndGet();
            } finally {
                doneSending();
            }
        }

        private void doneSending() {
            if (!sent) {
                sent = true;
                everyoneSent.countDown();
            }
        }

        /** The link to the hub: the first pull in a round waits until every phone has sent. */
        private final class RoundLink implements SyncTransport {

            @Override
            public PushResponse push(PushRequest request) {
                return timed(() -> hub.push(request));
            }

            @Override
            public PullResponse pull(PullRequest request) {
                doneSending();
                try {
                    everyoneSent.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted while waiting for the other phones", e);
                }
                return timed(() -> hub.pull(request));
            }

            private <T> T timed(Supplier<T> call) {
                long started = System.nanoTime();
                try {
                    return call.get();
                } catch (RuntimeException e) {
                    failedCalls.incrementAndGet();
                    throw e;
                } finally {
                    callNanos.add(System.nanoTime() - started);
                }
            }
        }

        private String randomField(RecordKind kind) {
            List<String> fields = kind.fields().keySet().stream().sorted().toList();
            return fields.get(random.nextInt(fields.size()));
        }

        private String randomValue(FieldType type) {
            return type == FieldType.COUNT
                    ? Integer.toString(random.nextInt(500))
                    : WORDS[random.nextInt(WORDS.length)];
        }
    }

    /** The hub logic in memory, one call at a time like the real hub. */
    private static final class InMemoryHub implements SyncTransport {

        private final Hub hub = new Hub(ReplicaId.of("hub-district"), new InMemoryStorage());
        private final ReentrantLock lock = new ReentrantLock();

        @Override
        public PushResponse push(PushRequest request) {
            lock.lock();
            try {
                return hub.push(request);
            } finally {
                lock.unlock();
            }
        }

        @Override
        public PullResponse pull(PullRequest request) {
            lock.lock();
            try {
                return hub.pull(request);
            } finally {
                lock.unlock();
            }
        }
    }
}
