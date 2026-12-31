package io.reliefmesh.harness;

/** Something that must always hold did not: a bug in the system under test. */
public final class InvariantViolation extends AssertionError {

    InvariantViolation(String message) {
        super(message);
    }
}
