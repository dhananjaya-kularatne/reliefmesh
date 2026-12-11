package io.reliefmesh.sdk;

import java.io.Serial;

/** The device's store could not read or write its data, for example because the disk failed. */
public class LocalStoreException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public LocalStoreException(String message, Throwable cause) {
        super(message, cause);
    }

    public LocalStoreException(String message) {
        super(message);
    }
}
