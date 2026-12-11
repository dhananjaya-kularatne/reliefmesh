package io.reliefmesh.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RecordKindTest {

    @Test
    void everyKindHasAStatus() {
        for (RecordKind kind : RecordKind.values()) {
            assertThat(kind.fields()).containsEntry("status", FieldType.TEXT);
        }
    }

    @Test
    void aRescueRequestHasTheFieldsOfAnSmsReport() {
        assertThat(RecordKind.RESCUE_REQUEST.fields()).containsOnlyKeys("location", "people", "situation", "status");
        assertThat(RecordKind.RESCUE_REQUEST.typeOf("people")).isEqualTo(FieldType.COUNT);
    }

    @Test
    void acceptsAValidValueForAField() {
        assertThatCode(() -> RecordKind.RESCUE_REQUEST.requireValid("people", "4")).doesNotThrowAnyException();
        assertThatCode(() -> RecordKind.SHELTER_STATUS.requireValid("name", "Kaduwela school")).doesNotThrowAnyException();
    }

    @Test
    void rejectsAFieldTheKindDoesNotHave() {
        assertThatThrownBy(() -> RecordKind.RESCUE_REQUEST.requireValid("peple", "4"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("RESCUE_REQUEST has no field \"peple\"");
        assertThatThrownBy(() -> RecordKind.SUPPLY_NEED.typeOf("age"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAValueTheFieldDoesNotAllow() {
        assertThatThrownBy(() -> RecordKind.MISSING_PERSON.requireValid("age", "about 40"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not a valid count");
    }
}
