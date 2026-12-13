package io.reliefmesh.sdk;

/** Records per message: halves after a failure, grows by a quarter after a success. */
final class BatchSize {

    private final int max;
    private int current;

    BatchSize(int max) {
        if (max < 1) {
            throw new IllegalArgumentException("max must be at least 1: " + max);
        }
        this.max = max;
        this.current = max;
    }

    int current() {
        return current;
    }

    void succeeded() {
        current = Math.min(max, current + Math.max(1, current / 4));
    }

    void failed() {
        current = Math.max(1, current / 2);
    }
}
