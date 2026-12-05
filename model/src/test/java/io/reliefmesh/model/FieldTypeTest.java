package io.reliefmesh.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class FieldTypeTest {

    @Test
    void textAcceptsAnyNonBlankText() {
        assertThat(FieldType.TEXT.accepts("Kaduwela")).isTrue();
        assertThat(FieldType.TEXT.accepts("on the roof, water rising")).isTrue();
    }

    @Test
    void textRejectsBlankText() {
        assertThat(FieldType.TEXT.accepts("")).isFalse();
        assertThat(FieldType.TEXT.accepts("   ")).isFalse();
    }

    @Test
    void textHasAMaximumLength() {
        assertThat(FieldType.TEXT.accepts("a".repeat(FieldType.MAX_TEXT_LENGTH))).isTrue();
        assertThat(FieldType.TEXT.accepts("a".repeat(FieldType.MAX_TEXT_LENGTH + 1))).isFalse();
    }

    @Test
    void countAcceptsWholeNumbers() {
        assertThat(FieldType.COUNT.accepts("0")).isTrue();
        assertThat(FieldType.COUNT.accepts("4")).isTrue();
        assertThat(FieldType.COUNT.accepts("999999999")).isTrue();
    }

    @Test
    void countAcceptsOnlyOneSpellingOfEachNumber() {
        assertThat(FieldType.COUNT.accepts("04")).isFalse();
        assertThat(FieldType.COUNT.accepts("+4")).isFalse();
        assertThat(FieldType.COUNT.accepts(" 4")).isFalse();
        assertThat(FieldType.COUNT.accepts("4.0")).isFalse();
    }

    @Test
    void countRejectsWhatIsNotACount() {
        assertThat(FieldType.COUNT.accepts("")).isFalse();
        assertThat(FieldType.COUNT.accepts("-1")).isFalse();
        assertThat(FieldType.COUNT.accepts("four")).isFalse();
        assertThat(FieldType.COUNT.accepts("1000000000")).isFalse();
    }

    @Test
    void requireReturnsAnAllowedValue() {
        assertThat(FieldType.COUNT.require("4")).isEqualTo("4");
    }

    @Test
    void requireRejectsAValueThatIsNotAllowed() {
        assertThatThrownBy(() -> FieldType.COUNT.require("four"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("not a valid count: \"four\"");
        assertThatThrownBy(() -> FieldType.TEXT.require(null))
                .isInstanceOf(NullPointerException.class);
    }
}
