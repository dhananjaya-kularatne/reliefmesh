package io.reliefmesh.crdt;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.Random;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * Checks that the law checks accept a correct merge and catch each kind of broken merge.
 */
class CrdtLawsTest {

    /** Merge keeps the larger number. Obeys all three laws. */
    record Max(int value) implements Crdt<Max> {
        @Override
        public Max merge(Max other) {
            return new Max(Math.max(value, other.value));
        }
    }

    /** Merge adds. Merging the same value twice counts it twice, so it is not idempotent. */
    record Sum(int value) implements Crdt<Sum> {
        @Override
        public Sum merge(Sum other) {
            return new Sum(value + other.value);
        }
    }

    /** Merge keeps this side and ignores the other, so the order matters. */
    record KeepMine(int value) implements Crdt<KeepMine> {
        @Override
        public KeepMine merge(KeepMine other) {
            return this;
        }
    }

    /** Merge takes the average, so the grouping matters. */
    record Average(int value) implements Crdt<Average> {
        @Override
        public Average merge(Average other) {
            return new Average((value + other.value) / 2);
        }
    }

    private static final Function<Random, Max> MAX = random -> new Max(random.nextInt(10));
    private static final Function<Random, Sum> SUM = random -> new Sum(random.nextInt(1, 10));
    private static final Function<Random, KeepMine> KEEP_MINE =
            random -> new KeepMine(random.nextInt(10));
    private static final Function<Random, Average> AVERAGE =
            random -> new Average(random.nextInt(100));

    @Test
    void acceptsAMergeThatObeysAllThreeLaws() {
        CrdtLaws.assertCommutative(MAX);
        CrdtLaws.assertAssociative(MAX);
        CrdtLaws.assertIdempotent(MAX);
    }

    @Test
    void catchesAMergeThatIsNotIdempotent() {
        assertThatThrownBy(() -> CrdtLaws.assertIdempotent(SUM)).isInstanceOf(AssertionError.class);
    }

    @Test
    void catchesAMergeThatIsNotCommutative() {
        assumeTrue(System.getProperty(Randomized.SEED_PROPERTY) == null, "a single replayed case may not hit the bug");
        assertThatThrownBy(() -> CrdtLaws.assertCommutative(KEEP_MINE))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void catchesAMergeThatIsNotAssociative() {
        assumeTrue(System.getProperty(Randomized.SEED_PROPERTY) == null, "a single replayed case may not hit the bug");
        assertThatThrownBy(() -> CrdtLaws.assertAssociative(AVERAGE))
                .isInstanceOf(AssertionError.class);
    }
}
