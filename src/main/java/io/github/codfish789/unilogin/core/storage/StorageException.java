package io.github.codfish789.unilogin.core.storage;

/** Storage-layer failure. Messages never contain credentials or connection strings. */
public final class StorageException extends RuntimeException {
    private final boolean uniqueViolation;

    public StorageException(String message) {
        this(message, null, false);
    }

    public StorageException(String message, Throwable cause) {
        this(message, cause, false);
    }

    public StorageException(String message, Throwable cause, boolean uniqueViolation) {
        super(message, cause);
        this.uniqueViolation = uniqueViolation;
    }

    public boolean isUniqueViolation() {
        return uniqueViolation;
    }
}
