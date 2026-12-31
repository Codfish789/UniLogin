package io.github.codfish789.unilogin.api.event;

/** Base class of all UniLogin public events. Pure data; never exposes credentials. */
public abstract class UniLoginEvent {
    private final long timestamp;

    protected UniLoginEvent(long timestamp) {
        this.timestamp = timestamp;
    }

    /** Epoch milliseconds UTC when the event was created. */
    public long getTimestamp() {
        return timestamp;
    }
}
