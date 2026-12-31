package io.github.codfish789.unilogin.api.event;

/**
 * Base class for all UniLogin API events. Event objects are immutable except for the cancellation
 * flag of {@link UniLoginPreAuthEvent}; they never contain passwords, hashes, salts, keys, nonces or
 * session credentials. Events are dispatched synchronously on the server main thread.
 *
 * @since 1.0.0
 */
public abstract class UniLoginEvent {
    private final long timestamp;

    /**
     * Creates an event stamped with the current time.
     *
     * @since 1.0.0
     */
    protected UniLoginEvent() {
        this(System.currentTimeMillis());
    }

    /**
     * Creates an event with an explicit timestamp.
     *
     * @param timestamp epoch milliseconds (UTC)
     * @since 1.0.0
     */
    protected UniLoginEvent(long timestamp) {
        this.timestamp = timestamp;
    }

    /**
     * Event creation time.
     *
     * @return epoch milliseconds (UTC)
     * @since 1.0.0
     */
    public long getTimestamp() {
        return timestamp;
    }
}
