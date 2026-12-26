package io.github.codfish789.unilogin.api.event;

/**
 * Single-method listener for all UniLogin events. Called synchronously on the server main thread;
 * implementations must return quickly (recommended &lt;= 50ms) and must not block or perform I/O.
 * Use {@code instanceof} to select event types and ignore unknown events. Exceptions are caught and
 * isolated by the dispatcher.
 *
 * @since 1.0.0
 */
@FunctionalInterface
public interface UniLoginEventListener {
    /**
     * Receives one event on the server main thread.
     *
     * @param event the event (never null)
     * @since 1.0.0
     */
    void onUniLoginEvent(UniLoginEvent event);
}
