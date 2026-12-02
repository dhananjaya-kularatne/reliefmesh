package io.reliefmesh.crdt.set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.Dot;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OrSetTest {

    private static final ReplicaId COLOMBO = ReplicaId.of("hub-colombo");
    private static final ReplicaId GAMPAHA = ReplicaId.of("hub-gampaha");

    @Test
    void startsEmpty() {
        assertThat(OrSet.<String>empty().elements()).isEmpty();
    }

    @Test
    void containsWhatWasAdded() {
        OrSet<String> missing = OrSet.<String>empty().add(COLOMBO, "Sunil").add(COLOMBO, "Kumari");

        assertThat(missing.elements()).containsExactlyInAnyOrder("Sunil", "Kumari");
        assertThat(missing.contains("Sunil")).isTrue();
    }

    @Test
    void doesNotContainWhatWasRemoved() {
        OrSet<String> missing = OrSet.<String>empty().add(COLOMBO, "Sunil").remove("Sunil");

        assertThat(missing.contains("Sunil")).isFalse();
    }

    @Test
    void canAddAgainAfterRemoving() {
        OrSet<String> missing = OrSet.<String>empty()
                .add(COLOMBO, "Sunil")
                .remove("Sunil")
                .add(COLOMBO, "Sunil");

        assertThat(missing.contains("Sunil")).isTrue();
    }

    @Test
    void eachAddGetsTheNextDotOfItsReplica() {
        OrSet<String> missing = OrSet.<String>empty().add(COLOMBO, "Sunil").add(COLOMBO, "Kumari");

        assertThat(missing.entries().get("Sunil")).containsExactly(new Dot(COLOMBO, 1));
        assertThat(missing.entries().get("Kumari")).containsExactly(new Dot(COLOMBO, 2));
    }

    @Test
    void anAddDeltaHoldsOnlyTheNewDotAndTheDotsItReplaces() {
        OrSet<String> missing = OrSet.<String>empty().add(COLOMBO, "Sunil").add(COLOMBO, "Kumari");

        OrSet<String> delta = missing.addDelta(GAMPAHA, "Sunil");

        assertThat(delta.entries()).isEqualTo(Map.of("Sunil", Set.of(new Dot(GAMPAHA, 1))));
        assertThat(delta.context()).containsExactlyInAnyOrder(new Dot(COLOMBO, 1), new Dot(GAMPAHA, 1));
    }

    @Test
    void addingAgainReplacesTheOlderDot() {
        OrSet<String> missing = OrSet.<String>empty().add(COLOMBO, "Sunil").add(GAMPAHA, "Sunil");

        assertThat(missing.entries().get("Sunil")).containsExactly(new Dot(GAMPAHA, 1));
    }

    @Test
    void aRemoveDeltaHoldsOnlyTheRemovedDots() {
        OrSet<String> missing = OrSet.<String>empty().add(COLOMBO, "Sunil").add(COLOMBO, "Kumari");

        OrSet<String> delta = missing.removeDelta("Sunil");

        assertThat(delta.entries()).isEmpty();
        assertThat(delta.context()).containsExactly(new Dot(COLOMBO, 1));
    }

    @Test
    void anAddMadeAtTheSameTimeAsARemoveWins() {
        OrSet<String> shared = OrSet.<String>empty().add(COLOMBO, "Sunil");

        OrSet<String> colombo = shared.remove("Sunil");
        OrSet<String> gampaha = shared.add(GAMPAHA, "Sunil");

        assertThat(colombo.merge(gampaha).contains("Sunil")).isTrue();
        assertThat(gampaha.merge(colombo).contains("Sunil")).isTrue();
    }

    @Test
    void aRemoveMadeAfterSeeingTheAddRemovesIt() {
        OrSet<String> colombo = OrSet.<String>empty().add(COLOMBO, "Sunil");
        OrSet<String> gampaha = OrSet.<String>empty().merge(colombo).remove("Sunil");

        assertThat(colombo.merge(gampaha).contains("Sunil")).isFalse();
    }

    @Test
    void aRemoveOnlyAffectsTheAddsItHasSeen() {
        OrSet<String> colombo = OrSet.<String>empty().add(COLOMBO, "Sunil");
        OrSet<String> gampaha = OrSet.<String>empty().add(GAMPAHA, "Sunil");

        OrSet<String> colomboRemoves = colombo.remove("Sunil");

        assertThat(colomboRemoves.merge(gampaha).contains("Sunil")).isTrue();
        assertThat(colomboRemoves.merge(gampaha).remove("Sunil").merge(gampaha).contains("Sunil")).isFalse();
    }

    @Test
    void anElementSeenRemovedIsNotBroughtBackByAnOldCopy() {
        OrSet<String> old = OrSet.<String>empty().add(COLOMBO, "Sunil");
        OrSet<String> current = old.remove("Sunil");

        assertThat(current.merge(old).contains("Sunil")).isFalse();
        assertThat(old.merge(current).contains("Sunil")).isFalse();
    }

    @Test
    void removingAnElementThatIsNotThereChangesNothing() {
        OrSet<String> missing = OrSet.<String>empty().add(COLOMBO, "Sunil");

        assertThat(missing.remove("Kumari")).isEqualTo(missing);
    }

    @Test
    void receivingTheSameDeltaTwiceChangesNothing() {
        OrSet<String> delta = OrSet.<String>empty().addDelta(COLOMBO, "Sunil");

        OrSet<String> once = OrSet.<String>empty().merge(delta);

        assertThat(once.merge(delta)).isEqualTo(once);
    }

    @Test
    void rejectsADotThatIsNotInTheContext() {
        Dot dot = new Dot(COLOMBO, 1);

        assertThatThrownBy(() -> new OrSet<>(Map.of("Sunil", Set.of(dot)), Set.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not in the context");
    }

    @Test
    void rejectsADotUsedForTwoElements() {
        Dot dot = new Dot(COLOMBO, 1);

        assertThatThrownBy(() -> new OrSet<>(Map.of("Sunil", Set.of(dot), "Kumari", Set.of(dot)), Set.of(dot)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("more than one element");
    }

    @Test
    void rejectsAMissingElement() {
        assertThatThrownBy(() -> OrSet.<String>empty().add(COLOMBO, null))
                .isInstanceOf(NullPointerException.class);
    }
}
