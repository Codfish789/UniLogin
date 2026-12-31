package io.github.codfish789.unilogin.api;

import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.api.ApiRuntime;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Stable, read-only public API of UniLogin (API Version 1.0.0). All methods are safe for third
 * party mods; there are no write/force-auth/sensitive-access methods. Public signatures never use
 * loader or Minecraft types.
 *
 * <p>Threading: non-blocking queries may be called from any thread; {@link #isRegistered(String)}
 * is blocking and must not be called on the server/render main thread. Events are dispatched
 * synchronously on the server main thread.</p>
 *
 * @since 1.0.0
 */
public final class UniLoginAPI {
    private UniLoginAPI() {
    }

    /**
     * Current API semantic version; always {@code "1.0.0"} and callable at any time.
     *
     * @return API version string
     * @since 1.0.0
     */
    public static String getApiVersion() {
        return "1.0.0";
    }

    /**
     * Whether the online player is currently usable (AUTHENTICATED or EXEMPT). Non-blocking,
     * thread-safe, memory-only; unknown/offline players return {@code false}.
     *
     * @param playerId final GameProfile UUID of the player (never {@code null})
     * @return {@code true} when authenticated or exempt
     * @throws NullPointerException if {@code playerId} is {@code null}
     * @throws UniLoginApiException if the server runtime is not initialized
     * @since 1.0.0
     */
    public static boolean isAuthenticated(UUID playerId) {
        if (playerId == null) {
            throw new NullPointerException("playerId");
        }
        return ApiRuntime.requireBackend().isAuthenticated(playerId);
    }

    /**
     * Whether the online player with the given name (case-insensitive, {@code Locale.ROOT}) is
     * authenticated or exempt. Non-blocking; invalid/unknown names return {@code false}.
     *
     * @param username player name (never {@code null})
     * @return {@code true} when that online player is authenticated or exempt
     * @throws NullPointerException if {@code username} is {@code null}
     * @throws UniLoginApiException if the server runtime is not initialized
     * @since 1.0.0
     */
    public static boolean isAuthenticatedByName(String username) {
        if (username == null) {
            throw new NullPointerException("username");
        }
        return ApiRuntime.requireBackend().isAuthenticatedByName(username);
    }

    /**
     * Whether an account row exists for the username (any auth source). Blocking database read;
     * must not be called on the server or client main thread (throws
     * {@link IllegalStateException} when the main thread is detected).
     *
     * @param username player name (case-insensitive; not trimmed)
     * @return {@code true} if an account exists
     * @throws NullPointerException if {@code username} is {@code null}
     * @throws IllegalStateException if called on the server main thread
     * @throws UniLoginApiException if not initialized or the database query fails (Fail-Closed)
     * @since 1.0.0
     */
    public static boolean isRegistered(String username) {
        if (username == null) {
            throw new NullPointerException("username");
        }
        return ApiRuntime.requireBackend().isRegistered(username);
    }

    /**
     * Asynchronous variant of {@link #isRegistered(String)}; runs on the auth worker pool and never
     * blocks the caller. Invalid usernames complete with {@code false}; database failures complete
     * exceptionally with {@link UniLoginApiException}. Cancelling the future only cancels downstream
     * completion, not necessarily the running JDBC query.
     *
     * @param username player name (never {@code null})
     * @return future result (never {@code null})
     * @throws NullPointerException if {@code username} is {@code null}
     * @since 1.0.0
     */
    public static CompletableFuture<Boolean> isRegisteredAsync(String username) {
        if (username == null) {
            throw new NullPointerException("username");
        }
        ApiRuntime.ApiBackend b = ApiRuntime.backendOrNull();
        if (b == null) {
            return io.github.codfish789.unilogin.core.util.J8.failedFuture(new UniLoginApiException("UniLogin API is not initialized"));
        }
        return b.isRegisteredAsync(username);
    }

    /**
     * Auth source of the account resolved for the online player. Non-blocking, memory-only;
     * unknown/offline/unresolved returns {@link AuthSource#UNKNOWN}.
     *
     * @param playerId final GameProfile UUID of the player (never {@code null})
     * @return resolved auth source or {@link AuthSource#UNKNOWN}
     * @throws NullPointerException if {@code playerId} is {@code null}
     * @throws UniLoginApiException if the server runtime is not initialized
     * @since 1.0.0
     */
    public static AuthSource getAuthSource(UUID playerId) {
        if (playerId == null) {
            throw new NullPointerException("playerId");
        }
        return ApiRuntime.requireBackend().getAuthSource(playerId);
    }

    /**
     * Authentication state of the online player. Non-blocking, thread-safe; unknown/offline UUIDs
     * return {@link AuthState#UNAUTHENTICATED}.
     *
     * @param playerId final GameProfile UUID of the player (never {@code null})
     * @return auth state
     * @throws NullPointerException if {@code playerId} is {@code null}
     * @throws UniLoginApiException if the server runtime is not initialized
     * @since 1.0.0
     */
    public static AuthState getAuthState(UUID playerId) {
        if (playerId == null) {
            throw new NullPointerException("playerId");
        }
        return ApiRuntime.requireBackend().getAuthState(playerId);
    }

    /**
     * Stable UUID for a username from UniLogin's perspective: the online player's final GameProfile
     * UUID when online, otherwise the offline-derived UUID v3 for the given string (1.7.10+).
     * Non-blocking, no database access; {@code null} for invalid/empty names.
     *
     * @param username player name (may be {@code null}; {@code null} is returned for invalid input)
     * @return stable UUID or {@code null}
     * @throws UniLoginApiException if the server runtime is not initialized
     * @since 1.0.0
     */
    public static UUID getPlayerUuid(String username) {
        if (username == null || username.isEmpty()) {
            return null;
        }
        return ApiRuntime.requireBackend().getPlayerUuid(username);
    }

    /**
     * Registers a global event listener. Idempotent for the same instance; thread-safe. Listeners
     * are invoked synchronously on the server main thread and must return quickly without blocking.
     *
     * @param listener listener instance (never {@code null})
     * @throws NullPointerException if {@code listener} is {@code null}
     * @since 1.0.0
     */
    public static void addEventListener(UniLoginEventListener listener) {
        ApiRuntime.addListener(listener);
    }

    /**
     * Removes a previously registered listener; no-op when absent. Thread-safe.
     *
     * @param listener listener instance (never {@code null})
     * @throws NullPointerException if {@code listener} is {@code null}
     * @since 1.0.0
     */
    public static void removeEventListener(UniLoginEventListener listener) {
        ApiRuntime.removeListener(listener);
    }

    /**
     * Registers a strong-premium SPI verifier (1.7.10+; ignored on 1.6.4). An existing verifier
     * with the same id is replaced. The provider id must be non-empty, at most 64 chars and free of
     * control characters.
     *
     * @param verifier verifier instance (never {@code null})
     * @throws NullPointerException if {@code verifier} is {@code null}
     * @throws IllegalArgumentException if the provider id is invalid
     * @since 1.0.0
     */
    public static void registerPremiumVerifier(PremiumVerifier verifier) {
        ApiRuntime.registerVerifier(verifier);
    }

    /**
     * Unregisters a premium verifier by provider id; no-op when absent.
     *
     * @param providerId provider id (never {@code null})
     * @throws NullPointerException if {@code providerId} is {@code null}
     * @since 1.0.0
     */
    public static void unregisterPremiumVerifier(String providerId) {
        ApiRuntime.unregisterVerifier(providerId);
    }
}
