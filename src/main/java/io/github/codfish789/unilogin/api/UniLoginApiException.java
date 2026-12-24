package io.github.codfish789.unilogin.api;

/**
 * Unchecked exception thrown when the UniLogin API is used before the server core is initialized,
 * or when a blocking API query fails because storage is unavailable. Messages never contain credentials.
 *
 * @since 1.0.0
 */
public class UniLoginApiException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /**
     * Creates a new exception.
     *
     * @param message safe human-readable message (never contains credentials)
     * @since 1.0.0
     */
    public UniLoginApiException(String message) {
        super(message);
    }

    /**
     * Creates a new exception with a cause.
     *
     * @param message safe human-readable message (never contains credentials)
     * @param cause underlying failure (must not contain credentials in its message)
     * @since 1.0.0
     */
    public UniLoginApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
