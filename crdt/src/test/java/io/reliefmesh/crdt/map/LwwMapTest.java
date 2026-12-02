package io.reliefmesh.crdt.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LwwMapTest {

    private static final ReplicaId KAMAL = ReplicaId.of("phone-kamal");
    private static final ReplicaId NIMALI = ReplicaId.of("phone-nimali");

    private static HlcTimestamp at(long wallTime, ReplicaId replica) {
        return new HlcTimestamp(wallTime, 0, replica);
    }

    @Test
    void startsWithNoFields() {
        LwwMap<String, String> shelter = LwwMap.empty();

        assertThat(shelter.keys()).isEmpty();
        assertThat(shelter.get("phone")).isEmpty();
    }

    @Test
    void returnsWhatWasPut() {
        LwwMap<String, String> shelter = LwwMap.<String, String>empty().put("phone", "0771234567", at(1_000, KAMAL));

        assertThat(shelter.get("phone")).contains("0771234567");
        assertThat(shelter.keys()).containsExactly("phone");
    }

    @Test
    void changesToDifferentFieldsAreAllKept() {
        LwwMap<String, String> start = LwwMap.<String, String>empty()
                .put("phone", "0771234567", at(1_000, KAMAL))
                .put("capacity", "50", at(1_000, NIMALI));

        LwwMap<String, String> kamals = start.put("phone", "0779999999", at(2_000, KAMAL));
        LwwMap<String, String> nimalis = start.put("capacity", "80", at(2_000, NIMALI));

        LwwMap<String, String> merged = kamals.merge(nimalis);
        assertThat(merged.asMap()).isEqualTo(Map.of("phone", "0779999999", "capacity", "80"));
        assertThat(nimalis.merge(kamals)).isEqualTo(merged);
    }

    @Test
    void twoChangesToTheSameFieldKeepTheLater() {
        LwwMap<String, String> kamals = LwwMap.<String, String>empty().put("capacity", "60", at(1_000, KAMAL));
        LwwMap<String, String> nimalis = LwwMap.<String, String>empty().put("capacity", "80", at(1_005, NIMALI));

        assertThat(kamals.merge(nimalis).get("capacity")).contains("80");
        assertThat(nimalis.merge(kamals).get("capacity")).contains("80");
    }

    @Test
    void aRemovedFieldHasNoValue() {
        LwwMap<String, String> shelter = LwwMap.<String, String>empty()
                .put("phone", "0771234567", at(1_000, KAMAL))
                .remove("phone", at(2_000, KAMAL));

        assertThat(shelter.get("phone")).isEmpty();
        assertThat(shelter.keys()).isEmpty();
        assertThat(shelter.asMap()).isEmpty();
    }

    @Test
    void aRemovalIsNotUndoneByACopyThatHadNotSeenIt() {
        LwwMap<String, String> old = LwwMap.<String, String>empty().put("phone", "0771234567", at(1_000, KAMAL));
        LwwMap<String, String> current = old.remove("phone", at(2_000, NIMALI));

        assertThat(current.merge(old).get("phone")).isEmpty();
        assertThat(old.merge(current).get("phone")).isEmpty();
    }

    @Test
    void aLaterPutBeatsAnEarlierRemove() {
        LwwMap<String, String> removed = LwwMap.<String, String>empty().remove("phone", at(1_000, KAMAL));
        LwwMap<String, String> put = LwwMap.<String, String>empty().put("phone", "0771234567", at(2_000, NIMALI));

        assertThat(removed.merge(put).get("phone")).contains("0771234567");
    }

    @Test
    void aLaterRemoveBeatsAnEarlierPut() {
        LwwMap<String, String> put = LwwMap.<String, String>empty().put("phone", "0771234567", at(1_000, NIMALI));
        LwwMap<String, String> removed = LwwMap.<String, String>empty().remove("phone", at(2_000, KAMAL));

        assertThat(put.merge(removed).get("phone")).isEmpty();
    }

    @Test
    void anOlderPutChangesNothing() {
        LwwMap<String, String> shelter = LwwMap.<String, String>empty().put("capacity", "80", at(2_000, NIMALI));

        assertThat(shelter.put("capacity", "60", at(1_000, KAMAL)).get("capacity")).contains("80");
    }

    @Test
    void aDeltaHoldsOnlyTheChangedField() {
        LwwMap<String, String> shelter = LwwMap.<String, String>empty()
                .put("phone", "0771234567", at(1_000, KAMAL))
                .put("capacity", "50", at(1_000, NIMALI));

        LwwMap<String, String> delta = shelter.putDelta("capacity", "80", at(2_000, NIMALI));

        assertThat(delta.fields()).containsOnlyKeys("capacity");
        assertThat(shelter.merge(delta)).isEqualTo(shelter.put("capacity", "80", at(2_000, NIMALI)));
    }

    @Test
    void receivingTheSameDeltaTwiceChangesNothing() {
        LwwMap<String, String> delta = LwwMap.<String, String>empty().putDelta("phone", "0771234567", at(1_000, KAMAL));

        LwwMap<String, String> once = LwwMap.<String, String>empty().merge(delta);

        assertThat(once.merge(delta)).isEqualTo(once);
    }

    @Test
    void rejectsAPutAndARemoveWithTheSameTimestamp() {
        LwwMap<String, String> put = LwwMap.<String, String>empty().put("phone", "0771234567", at(1_000, KAMAL));

        assertThatThrownBy(() -> put.remove("phone", at(1_000, KAMAL)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAMissingKeyOrValue() {
        assertThatThrownBy(() -> LwwMap.<String, String>empty().put(null, "x", at(1_000, KAMAL)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> LwwMap.<String, String>empty().put("phone", null, at(1_000, KAMAL)))
                .isInstanceOf(NullPointerException.class);
    }
}
