package io.reliefmesh.crdt;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Random;
import java.util.function.Function;

/**
 * Checks that a {@link Crdt} type obeys the three merge laws, using many random values.
 *
 * <p>Every CRDT type's tests call these with a generator for random values of that type.
 */
public final class CrdtLaws {

    private CrdtLaws() {}

    /** {@code a.merge(b)} equals {@code b.merge(a)}: the order of merging does not matter. */
    public static <T extends Crdt<T>> void assertCommutative(Function<Random, T> generator) {
        Randomized.check(random -> {
            T a = generator.apply(random);
            T b = generator.apply(random);

            assertThat(a.merge(b)).as("a.merge(b) for a=%s, b=%s", a, b).isEqualTo(b.merge(a));
        });
    }

    /** {@code (a merge b) merge c} equals {@code a merge (b merge c)}: grouping does not matter. */
    public static <T extends Crdt<T>> void assertAssociative(Function<Random, T> generator) {
        Randomized.check(random -> {
            T a = generator.apply(random);
            T b = generator.apply(random);
            T c = generator.apply(random);

            assertThat(a.merge(b).merge(c))
                    .as("(a merge b) merge c for a=%s, b=%s, c=%s", a, b, c)
                    .isEqualTo(a.merge(b.merge(c)));
        });
    }

    /** {@code a.merge(a)} equals {@code a}: merging the same thing again changes nothing. */
    public static <T extends Crdt<T>> void assertIdempotent(Function<Random, T> generator) {
        Randomized.check(random -> {
            T a = generator.apply(random);

            assertThat(a.merge(a)).as("a.merge(a) for a=%s", a).isEqualTo(a);
        });
    }
}
