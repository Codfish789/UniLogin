package io.github.codfish789.unilogin.api.event;

/**
 * Single-method listener registered with {@code UniLoginAPI.addEventListener}. Called
 * synchronously on the server main thread; must return quickly, must not block or do
 * I/O, and should use {@code instanceof} to pick the event types it handles.
 */
@FunctionalInterface
public interface UniLoginEventListener {
    void onUniLoginEvent(UniLoginEvent event);
}
