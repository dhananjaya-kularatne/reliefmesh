package io.reliefmesh.crdt;

import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.counter.GCounter;
import io.reliefmesh.crdt.counter.PNCounter;
import io.reliefmesh.crdt.map.LwwMap;
import io.reliefmesh.crdt.register.LwwRegister;
import io.reliefmesh.crdt.set.OrSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Every CRDT type converges when replicas exchange changes over an unreliable network. */
class ConvergenceTest {

    private static final List<String> NAMES = List.of("Sunil", "Kumari", "Nuwan");
    private static final List<String> FIELDS = List.of("name", "phone", "capacity");

    @Test
    void growOnlyCounter() {
        Convergence.assertConverges(
                GCounter.empty(),
                (replica, current, clock, random) -> current.incrementDelta(replica, random.nextLong(1, 6)));
    }

    @Test
    void upDownCounter() {
        Convergence.assertConverges(
                PNCounter.empty(),
                (replica, current, clock, random) -> random.nextBoolean()
                        ? current.incrementDelta(replica, random.nextLong(1, 6))
                        : current.decrementDelta(replica, random.nextLong(1, 6)));
    }

    @Test
    void lastWriterWinsRegister() {
        Convergence.assertConverges(
                LwwRegister.of("UNKNOWN", new HlcTimestamp(0, 0, ReplicaId.of("initial"))),
                (replica, current, clock, random) ->
                        LwwRegister.of(random.nextBoolean() ? "FULL" : "HAS SPACE", clock.now()));
    }

    @Test
    void observedRemoveSet() {
        Convergence.assertConverges(
                OrSet.<String>empty(),
                (replica, current, clock, random) -> {
                    String name = NAMES.get(random.nextInt(NAMES.size()));
                    return random.nextInt(5) < 3 ? current.addDelta(replica, name) : current.removeDelta(name);
                });
    }

    @Test
    void lastWriterWinsMap() {
        Convergence.assertConverges(
                LwwMap.<String, String>empty(),
                (replica, current, clock, random) -> {
                    String field = FIELDS.get(random.nextInt(FIELDS.size()));
                    return random.nextInt(4) == 0
                            ? current.removeDelta(field, clock.now())
                            : current.putDelta(field, "value-" + random.nextInt(100), clock.now());
                });
    }
}
