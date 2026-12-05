package io.reliefmesh.model;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * What a field of a record may hold. Every value is stored as text, and the type decides which
 * texts are allowed.
 *
 * <p>Each allowed value has exactly one spelling. A count is {@code "4"}, never {@code "04"}
 * or {@code " 4"}, so two replicas that hold the same value always hold the same text.
 */
public enum FieldType {

    /** Free text: not blank, at most {@value #MAX_TEXT_LENGTH} characters. */
    TEXT {
        @Override
        public boolean accepts(String value) {
            return !value.isBlank() && value.length() <= MAX_TEXT_LENGTH;
        }
    },

    /** A whole number from 0 to 999,999,999, written without leading zeros or signs. */
    COUNT {
        @Override
        public boolean accepts(String value) {
            return COUNT_PATTERN.matcher(value).matches();
        }
    };

    /** The longest text a {@link #TEXT} field accepts. */
    public static final int MAX_TEXT_LENGTH = 1_000;

    private static final Pattern COUNT_PATTERN = Pattern.compile("0|[1-9][0-9]{0,8}");

    /** Returns whether {@code value} is allowed in a field of this type. */
    public abstract boolean accepts(String value);

    /**
     * Returns {@code value} if it is allowed in a field of this type.
     *
     * @throws IllegalArgumentException if it is not
     */
    public String require(String value) {
        Objects.requireNonNull(value, "value");
        if (!accepts(value)) {
            throw new IllegalArgumentException("not a valid " + name().toLowerCase() + ": \"" + value + "\"");
        }
        return value;
    }
}
