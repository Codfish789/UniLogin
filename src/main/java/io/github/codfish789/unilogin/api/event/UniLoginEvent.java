package io.github.codfish789.unilogin.api.event;

/**
 * Base class of all UniLogin events. Events are immutable read-only observations (except the
 * cancellation flag of {@link UniLoginPreAuthEvent}), are dispatched synchronously on the server
 * main thread, and never contain passwords, hashes, salts, keys, nonces or tokens.
 *
 * @since 1.0.0
 */
public abstract class UniLoginEvent {
    private final long timestamp;

    /**
     * Internal constructor; event objects are created by the UniLogin core only.
     *
     * @param timestamp epoch milliseconds (UTC) when the event was created
     * @since 1.0.0
     */
    protected UniLoginEvent(long timestamp) {
        this.timestamp = timestamp;
    }

    /**
     * Returns the event creation time.
     *
     * @return epoch milliseconds (UTC)
     * @since 1.0.0
     */
    public long getTimestamp() {
        return timestamp;
    }
}
