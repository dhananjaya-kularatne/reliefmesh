package io.reliefmesh.crdt.set;

import static org.assertj.core.api.Assertions.assertThat;

import io.reliefmesh.crdt.CrdtLaws;
import io.reliefmesh.crdt.Randomized;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.Dot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OrSetPropertiesTest {

    private static final List<ReplicaId> REPLICAS =
            List.of(ReplicaId.of("a"), ReplicaId.of("b"), ReplicaId.of("c"));
    private static final List<String> ELEMENTS = List.of("x", "y", "z");

    @Test
    void mergeIsCommutative() {
        CrdtLaws.assertCommutative(OrSetPropertiesTest::randomSet);
    }

    @Test
    void mergeIsAssociative() {
        CrdtLaws.assertAssociative(OrSetPropertiesTest::randomSet);
    }

    @Test
    void mergeIsIdempotent() {
        CrdtLaws.assertIdempotent(OrSetPropertiesTest::randomSet);
    }

    /**
     * Two receivers get every delta in their own random order, some twice, and must equal the merge
     * of every final copy.
     */
    @Test
    void receiversConvergeWhateverTheOrder() {
        Randomized.check(random -> {
            Map<ReplicaId, OrSet<String>> copies = new HashMap<>();
            REPLICAS.forEach(replica -> copies.put(replica, OrSet.empty()));
            List<OrSet<String>> sent = new ArrayList<>();

            int changes = random.nextInt(1, 40);
            for (int i = 0; i < changes; i++) {
                ReplicaId replica = REPLICAS.get(random.nextInt(REPLICAS.size()));
                OrSet<String> copy = copies.get(replica);
                if (!sent.isEmpty() && random.nextInt(3) == 0) {
                    copy = copy.merge(sent.get(random.nextInt(sent.size())));
                }
                String element = ELEMENTS.get(random.nextInt(ELEMENTS.size()));
                OrSet<String> delta = random.nextInt(5) < 3
                        ? copy.addDelta(replica, element)
                        : copy.removeDelta(element);
                copies.put(replica, copy.merge(delta));
                sent.add(delta);
            }

            OrSet<String> everything = OrSet.empty();
            for (OrSet<String> copy : copies.values()) {
                everything = everything.merge(copy);
            }

            assertThat(receive(sent, random)).isEqualTo(everything);
            assertThat(receive(sent, random)).isEqualTo(everything);
        });
    }

    /** Delivers every delta in a random order, some of them twice, and merges them. */
    private static OrSet<String> receive(List<OrSet<String>> deltas, Random random) {
        List<OrSet<String>> delivered = new ArrayList<>(deltas);
        for (OrSet<String> delta : deltas) {
            if (random.nextInt(3) == 0) {
                delivered.add(delta);
            }
        }
        Collections.shuffle(delivered, random);

        OrSet<String> result = OrSet.empty();
        for (OrSet<String> delta : delivered) {
            result = result.merge(delta);
        }
        return result;
    }

    /**
     * A random valid set over a small pool of dots, where each dot always belongs to the same
     * element.
     */
    private static OrSet<String> randomSet(Random random) {
        Set<Dot> context = new HashSet<>();
        Map<String, Set<Dot>> entries = new HashMap<>();
        for (int r = 0; r < REPLICAS.size(); r++) {
            for (int counter = 1; counter <= 4; counter++) {
                if (random.nextBoolean()) {
                    Dot dot = new Dot(REPLICAS.get(r), counter);
                    context.add(dot);
                    if (random.nextBoolean()) {
                        String element = ELEMENTS.get((r + counter) % ELEMENTS.size());
                        entries.computeIfAbsent(element, e -> new HashSet<>()).add(dot);
                    }
                }
            }
        }
        return new OrSet<>(entries, context);
    }
}
