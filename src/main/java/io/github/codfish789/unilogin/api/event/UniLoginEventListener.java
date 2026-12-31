package io.github.codfish789.unilogin.api.event;

/**
 * Listener for all UniLogin API events. Invoked synchronously on the server main thread in
 * registration order. Listeners must return quickly (recommended &lt;= 50 ms), must not block, must
 * not perform database/network/file I/O, and must not throw (exceptions are caught and isolated).
 * Listeners should use {@code instanceof} to select the event types they care about.
 *
 * @since 1.0.0
 */
@FunctionalInterface
public interface UniLoginEventListener {
    /**
     * Called for every dispatched event.
     *
     * @param event the event (never {@code null})
     * @since 1.0.0
     */
    void onUniLoginEvent(UniLoginEvent event);
}
