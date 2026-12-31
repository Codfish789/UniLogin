package io.github.codfish789.unilogin.api;

/**
 * Unchecked exception thrown by the public API for unavailable/failed operations. Messages never
 * contain credentials, hashes, salts, keys or session data.
 *
 * @since 1.0.0
 */
public final class UniLoginApiException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with a safe message.
     *
     * @param message safe diagnostic message (no secrets)
     * @since 1.0.0
     */
    public UniLoginApiException(String message) {
        super(message);
    }

    /**
     * Creates an exception with a safe message and cause.
     *
     * @param message safe diagnostic message (no secrets)
     * @param cause underlying cause
     * @since 1.0.0
     */
    public UniLoginApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
