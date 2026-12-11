package io.reliefmesh.crdt.map;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.CrdtLaws;
import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.clock.HybridLogicalClock;
import io.reliefmesh.crdt.register.LwwRegister;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;

class LwwMapPropertiesTest {

    private static final List<ReplicaId> REPLICAS =
            List.of(ReplicaId.of("a"), ReplicaId.of("b"), ReplicaId.of("c"));
    private static final List<String> KEYS = List.of("name", "phone", "capacity");

    @Test
    void mergeIsCommutative() {
        CrdtLaws.assertCommutative(LwwMapPropertiesTest::randomMap);
    }

    @Test
    void mergeIsAssociative() {
        CrdtLaws.assertAssociative(LwwMapPropertiesTest::randomMap);
    }

    @Test
    void mergeIsIdempotent() {
        CrdtLaws.assertIdempotent(LwwMapPropertiesTest::randomMap);
    }

    /**
     * Two receivers get every change in their own random order, some twice, and must end identical.
     */
    @Test
    void receiversConvergeOnTheLatestWriteOfEachField() {
        Randomized.check(random -> {
            List<HybridLogicalClock> clocks = new ArrayList<>();
            for (ReplicaId replica : REPLICAS) {
                long skewedTime = 1_000_000 + random.nextLong(-30_000, 30_001);
                clocks.add(new HybridLogicalClock(replica, () -> skewedTime, Duration.ofSeconds(60)));
            }

            List<LwwMap<String, String>> sent = new ArrayList<>();
            Map<String, HlcTimestamp> latestTimestamp = new HashMap<>();
            Map<String, Optional<String>> latestValue = new HashMap<>();
            int changes = random.nextInt(1, 30);
            for (int i = 0; i < changes; i++) {
                HlcTimestamp timestamp = clocks.get(random.nextInt(clocks.size())).now();
                String key = KEYS.get(random.nextInt(KEYS.size()));
                Optional<String> value = random.nextInt(4) == 0 ? Optional.empty() : Optional.of("v" + i);
                LwwMap<String, String> delta = value.isPresent()
                        ? LwwMap.<String, String>empty().putDelta(key, value.get(), timestamp)
                        : LwwMap.<String, String>empty().removeDelta(key, timestamp);
                sent.add(delta);
                if (!latestTimestamp.containsKey(key) || timestamp.isAfter(latestTimestamp.get(key))) {
                    latestTimestamp.put(key, timestamp);
                    latestValue.put(key, value);
                }
            }

            LwwMap<String, String> first = receive(sent, random);
            LwwMap<String, String> second = receive(sent, random);

            assertThat(first).isEqualTo(second);
            for (String key : KEYS) {
                assertThat(first.get(key)).isEqualTo(latestValue.getOrDefault(key, Optional.empty()));
            }
        });
    }

    /** Delivers every delta in a random order, some of them twice, and merges them. */
    private static LwwMap<String, String> receive(List<LwwMap<String, String>> deltas, Random random) {
        List<LwwMap<String, String>> delivered = new ArrayList<>(deltas);
        for (LwwMap<String, String> delta : deltas) {
            if (random.nextInt(3) == 0) {
                delivered.add(delta);
            }
        }
        Collections.shuffle(delivered, random);

        LwwMap<String, String> result = LwwMap.empty();
        for (LwwMap<String, String> delta : delivered) {
            result = result.merge(delta);
        }
        return result;
    }

    /**
     * A random map with timestamps from a small range so ties are common. One timestamp on one key
     * is always one write.
     */
    private static LwwMap<String, String> randomMap(Random random) {
        Map<String, LwwRegister<Optional<String>>> fields = new HashMap<>();
        for (String key : KEYS) {
            if (random.nextBoolean()) {
                HlcTimestamp timestamp = new HlcTimestamp(
                        random.nextInt(4), random.nextInt(3), REPLICAS.get(random.nextInt(REPLICAS.size())));
                Optional<String> value = timestamp.logical() == 0
                        ? Optional.empty()
                        : Optional.of(key + "@" + timestamp);
                fields.put(key, LwwRegister.of(value, timestamp));
            }
        }
        return new LwwMap<>(fields);
    }
}
