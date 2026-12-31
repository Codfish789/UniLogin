package io.github.codfish789.unilogin.api.event;

/**
 * Base class of all UniLogin API events. Events are immutable (except the cancellation flag of
 * {@link UniLoginPreAuthEvent}) and never contain passwords, hashes, salts, keys, nonces or
 * session credentials. Events are dispatched synchronously on the server main thread.
 *
 * @since 1.0.0
 */
public abstract class UniLoginEvent {
    private final long timestamp;

    /**
     * Creates an event stamped with the current time.
     *
     * @param timestamp event creation time in epoch milliseconds UTC
     * @since 1.0.0
     */
    protected UniLoginEvent(long timestamp) {
        this.timestamp = timestamp;
    }

    /**
     * Returns the event creation time in epoch milliseconds UTC.
     *
     * @return timestamp (ms since epoch UTC)
     * @since 1.0.0
     */
    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "{timestamp=" + timestamp + "}";
    }
}
