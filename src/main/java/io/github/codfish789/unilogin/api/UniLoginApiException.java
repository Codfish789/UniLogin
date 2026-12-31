package io.github.codfish789.unilogin.api;

/**
 * Unchecked exception thrown by the UniLogin public API when the API is not initialized or when a
 * blocking query fails (for example because storage is unavailable). Messages never contain
 * credentials.
 *
 * @since 1.0.0
 */
public final class UniLoginApiException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with a safe message.
     *
     * @param message safe diagnostic message
     * @since 1.0.0
     */
    public UniLoginApiException(String message) {
        super(message);
    }

    /**
     * Creates an exception with a safe message and cause.
     *
     * @param message safe diagnostic message
     * @param cause underlying cause (must not contain credentials)
     * @since 1.0.0
     */
    public UniLoginApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
