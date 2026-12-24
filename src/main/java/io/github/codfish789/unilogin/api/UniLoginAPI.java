package io.github.codfish789.unilogin.api;

import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.ApiBridge;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * UniLogin public read-only API (API Version 1.0.0).
 *
 * <p>All methods except {@link #getApiVersion()} require the UniLogin server core to be initialized;
 * before that they throw {@link UniLoginApiException}. Null arguments throw {@link NullPointerException}.
 * Non-blocking queries are thread-safe and may be called from any thread (including the server main
 * thread and network threads). {@link #isRegistered(String)} is the only blocking call and must not
 * be called from the server main thread. No method returns password material, hashes, salts, keys,
 * nonces or session tokens.</p>
 *
 * @since 1.0.0
 */
public final class UniLoginAPI {
    private UniLoginAPI() {
    }

    /**
     * Returns the semantic API version implemented by this build; always {@code "1.0.0"}.
     * Callable at any time, even before initialization.
     *
     * @return API version string
     * @since 1.0.0
     */
    public static String getApiVersion() {
        return "1.0.0";
    }

    /**
     * Returns whether an online player may act ({@code AUTHENTICATED} or {@code EXEMPT}).
     * Non-blocking memory read; unknown/offline UUIDs return false.
     *
     * @param playerId final player UUID (never null)
     * @return true if authenticated or exempt
     * @throws NullPointerException if {@code playerId} is null
     * @throws UniLoginApiException if the API is not initialized
     * @since 1.0.0
     */
    public static boolean isAuthenticated(UUID playerId) {
        return ApiBridge.isAuthenticated(checkNotNull(playerId, "playerId"));
    }

    /**
     * Looks up an online player by name (case-insensitive, {@code Locale.ROOT} lowercase, no trim)
     * and returns whether that player may act. Invalid names return false.
     *
     * @param username player name (never null)
     * @return true if an online player with this name is authenticated or exempt
     * @throws NullPointerException if {@code username} is null
     * @throws UniLoginApiException if the API is not initialized
     * @since 1.0.0
     */
    public static boolean isAuthenticatedByName(String username) {
        return ApiBridge.isAuthenticatedByName(checkNotNull(username, "username"));
    }

    /**
     * Blocking query: whether an account row exists for this username (any source, online or not).
     * Must not be called from the server main thread; doing so throws {@link IllegalStateException}.
     * Invalid usernames return false. Storage failure throws {@link UniLoginApiException} (fail-closed).
     *
     * @param username player name (never null)
     * @return true if an account exists
     * @throws NullPointerException if {@code username} is null
     * @throws IllegalStateException if called from the server main thread
     * @throws UniLoginApiException if not initialized or storage is unavailable
     * @since 1.0.0
     */
    public static boolean isRegistered(String username) {
        return ApiBridge.isRegistered(checkNotNull(username, "username"));
    }

    /**
     * Asynchronous variant of {@link #isRegistered(String)}; never blocks the calling thread.
     * Invalid usernames complete immediately with {@code false}. Storage failure completes
     * exceptionally with {@link UniLoginApiException}. The callback runs on an authentication worker
     * thread; do not touch the world directly from it.
     *
     * @param username player name (never null)
     * @return future result
     * @throws NullPointerException if {@code username} is null
     * @throws UniLoginApiException if the API is not initialized
     * @since 1.0.0
     */
    public static CompletableFuture<Boolean> isRegisteredAsync(String username) {
        return ApiBridge.isRegisteredAsync(checkNotNull(username, "username"));
    }

    /**
     * Returns the source of the online player's resolved account, or {@code UNKNOWN} when no account
     * is resolved / the player is offline / unknown. Non-blocking memory read; does not query storage.
     *
     * @param playerId final player UUID (never null)
     * @return account source or {@link AuthSource#UNKNOWN}
     * @throws NullPointerException if {@code playerId} is null
     * @throws UniLoginApiException if the API is not initialized
     * @since 1.0.0
     */
    public static AuthSource getAuthSource(UUID playerId) {
        return ApiBridge.getAuthSource(checkNotNull(playerId, "playerId"));
    }

    /**
     * Returns the authentication state of an online player; unknown/offline UUIDs return
     * {@link AuthState#UNAUTHENTICATED}. Non-blocking memory read.
     *
     * @param playerId final player UUID (never null)
     * @return current state (never null)
     * @throws NullPointerException if {@code playerId} is null
     * @throws UniLoginApiException if the API is not initialized
     * @since 1.0.0
     */
    public static AuthState getAuthState(UUID playerId) {
        return ApiBridge.getAuthState(checkNotNull(playerId, "playerId"));
    }

    /**
     * Returns a stable UUID for a username without touching storage: for an online player the final
     * GameProfile UUID; otherwise the offline-derived v3 UUID of the given string (1.7.10+).
     * Invalid/empty usernames return null.
     *
     * @param username player name (never null)
     * @return UUID or null for an invalid name
     * @throws NullPointerException if {@code username} is null
     * @throws UniLoginApiException if the API is not initialized
     * @since 1.0.0
     */
    public static UUID getPlayerUuid(String username) {
        return ApiBridge.getPlayerUuid(checkNotNull(username, "username"));
    }

    /**
     * Adds a global event listener (idempotent per listener instance; thread-safe). The listener is
     * invoked synchronously on the server main thread and must return quickly.
     *
     * @param listener listener (never null)
     * @throws NullPointerException if {@code listener} is null
     * @throws UniLoginApiException if the API is not initialized
     * @since 1.0.0
     */
    public static void addEventListener(UniLoginEventListener listener) {
        ApiBridge.addEventListener(checkNotNull(listener, "listener"));
    }

    /**
     * Removes a global event listener; unknown listeners are a no-op. Thread-safe.
     *
     * @param listener listener (never null)
     * @throws NullPointerException if {@code listener} is null
     * @throws UniLoginApiException if the API is not initialized
     * @since 1.0.0
     */
    public static void removeEventListener(UniLoginEventListener listener) {
        ApiBridge.removeEventListener(checkNotNull(listener, "listener"));
    }

    /**
     * Registers (or replaces by id) a strong-trust premium verifier used for subsequent decisions.
     *
     * @param verifier verifier (never null; {@link PremiumVerifier#id()} must be a non-empty id)
     * @throws NullPointerException if {@code verifier} is null
     * @throws IllegalArgumentException if the provider id is null/empty/contains control characters or exceeds 64 chars
     * @throws UniLoginApiException if the API is not initialized
     * @since 1.0.0
     */
    public static void registerPremiumVerifier(PremiumVerifier verifier) {
        ApiBridge.registerPremiumVerifier(checkNotNull(verifier, "verifier"));
    }

    /**
     * Unregisters a premium verifier by id; unknown ids are a no-op.
     *
     * @param providerId provider id (never null)
     * @throws NullPointerException if {@code providerId} is null
     * @throws UniLoginApiException if the API is not initialized
     * @since 1.0.0
     */
    public static void unregisterPremiumVerifier(String providerId) {
        ApiBridge.unregisterPremiumVerifier(checkNotNull(providerId, "providerId"));
    }

    private static <T> T checkNotNull(T value, String name) {
        if (value == null) {
            throw new NullPointerException(name + " must not be null");
        }
        return value;
    }
}
