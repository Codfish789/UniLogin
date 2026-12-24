package io.github.codfish789.unilogin.api.event;

/**
 * Single-method listener for all UniLogin API events. Called synchronously on the server main
 * thread; implementations must return quickly, must not block or perform database/network/file I/O
 * and must not throw (exceptions are isolated and logged). Use {@code instanceof} to select the
 * event types you care about.
 *
 * @since 1.0.0
 */
@FunctionalInterface
public interface UniLoginEventListener {
    /**
     * Called for every dispatched event, in registration order.
     *
     * @param event the event (never {@code null})
     * @since 1.0.0
     */
    void onUniLoginEvent(UniLoginEvent event);
}
