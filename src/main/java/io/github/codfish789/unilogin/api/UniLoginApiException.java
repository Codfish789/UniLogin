package io.github.codfish789.unilogin.api;

/** Unchecked failure for UniLogin public API operations that cross the storage boundary. */
public final class UniLoginApiException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public UniLoginApiException(String message) {
        super(message);
    }

    public UniLoginApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
