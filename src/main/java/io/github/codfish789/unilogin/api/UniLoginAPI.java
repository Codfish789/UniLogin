package io.github.codfish789.unilogin.api;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.ApiGateway;

/**
 * Read-only public API of UniLogin. All methods are thread-safe. Except for
 * {@link #getApiVersion()}, methods require the UniLogin server to be initialized; calling them
 * earlier throws {@link UniLoginApiException}. Non-blocking queries may be called from any thread;
 * only {@link #isRegistered(String)} blocks and must not run on the server main thread.
 *
 * @since 1.0.0
 */
public final class UniLoginAPI {
    private UniLoginAPI() {
    }

    /**
     * API semantic version; always {@code "1.0.0"} for this contract revision. Callable at any time.
     *
     * @return {@code "1.0.0"}
     * @since 1.0.0
     */
    public static String getApiVersion() {
        return "1.0.0";
    }

    /**
     * Whether the player is currently usable: {@code AUTHENTICATED} or {@code EXEMPT}. Non-blocking,
     * memory only, thread-safe.
     *
     * @param playerId player UUID (never {@code null})
     * @return {@code true} when authenticated or exempt
     * @throws NullPointerException if {@code playerId} is null
     * @since 1.0.0
     */
    public static boolean isAuthenticated(UUID playerId) {
        ApiGateway.require();
        if (playerId == null) {
            throw new NullPointerException("playerId");
        }
        return ApiGateway.backend().isAuthenticated(playerId);
    }

    /**
     * Whether an online player with the given username (case-insensitive root-locale match) is
     * authenticated or exempt. Non-blocking.
     *
     * @param username username (never {@code null})
     * @return {@code true} when an online matching player is authenticated/exempt
     * @throws NullPointerException if {@code username} is null
     * @since 1.0.0
     */
    public static boolean isAuthenticatedByName(String username) {
        ApiGateway.require();
        if (username == null) {
            throw new NullPointerException("username");
        }
        return ApiGateway.backend().isAuthenticatedByName(username);
    }

    /**
     * Blocking database query: whether an account row exists for the username. Must not be called on
     * the server main thread or the client render thread (throws {@link IllegalStateException}).
     *
     * @param username username (never {@code null})
     * @return {@code true} when a row exists
     * @throws NullPointerException if {@code username} is null
     * @throws IllegalStateException on the server main thread
     * @throws UniLoginApiException when storage is unavailable
     * @since 1.0.0
     */
    public static boolean isRegistered(String username) {
        ApiGateway.require();
        if (username == null) {
            throw new NullPointerException("username");
        }
        return ApiGateway.backend().isRegistered(username);
    }

    /**
     * Asynchronous variant of {@link #isRegistered(String)}. Never blocks the caller. Invalid
     * usernames complete with {@code false}; storage failures complete exceptionally with
     * {@link UniLoginApiException}. Cancelling the future only cancels downstream completion.
     *
     * @param username username (never {@code null})
     * @return future completed on an auth worker thread
     * @throws NullPointerException if {@code username} is null
     * @since 1.0.0
     */
    public static CompletableFuture<Boolean> isRegisteredAsync(String username) {
        ApiGateway.require();
        if (username == null) {
            throw new NullPointerException("username");
        }
        return ApiGateway.backend().isRegisteredAsync(username);
    }

    /**
     * Auth source of an online player's resolved account; {@link AuthSource#UNKNOWN} when unknown,
     * offline or unresolvable. Non-blocking, does not query storage.
     *
     * @param playerId player UUID (never {@code null})
     * @return source or {@code UNKNOWN}
     * @throws NullPointerException if {@code playerId} is null
     * @since 1.0.0
     */
    public static AuthSource getAuthSource(UUID playerId) {
        ApiGateway.require();
        if (playerId == null) {
            throw new NullPointerException("playerId");
        }
        return ApiGateway.backend().getAuthSource(playerId);
    }

    /**
     * Current authentication state of an online player; {@link AuthState#UNAUTHENTICATED} when not
     * online or unknown. Non-blocking.
     *
     * @param playerId player UUID (never {@code null})
     * @return current state
     * @throws NullPointerException if {@code playerId} is null
     * @since 1.0.0
     */
    public static AuthState getAuthState(UUID playerId) {
        ApiGateway.require();
        if (playerId == null) {
            throw new NullPointerException("playerId");
        }
        return ApiGateway.backend().getAuthState(playerId);
    }

    /**
     * Stable UniLogin UUID for a username: the final GameProfile UUID when online, otherwise the
     * offline-derived UUID computed from the given string. Does not query storage. Returns
     * {@code null} for empty/invalid usernames.
     *
     * @param username username (never {@code null})
     * @return UUID or {@code null}
     * @throws NullPointerException if {@code username} is null
     * @since 1.0.0
     */
    public static UUID getPlayerUuid(String username) {
        ApiGateway.require();
        if (username == null) {
            throw new NullPointerException("username");
        }
        return ApiGateway.backend().getPlayerUuid(username);
    }

    /**
     * Registers a global event listener. Idempotent per listener instance; thread-safe.
     *
     * @param listener listener (never {@code null})
     * @throws NullPointerException if {@code listener} is null
     * @since 1.0.0
     */
    public static void addEventListener(UniLoginEventListener listener) {
        ApiGateway.require();
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        ApiGateway.backend().addEventListener(listener);
    }

    /**
     * Removes a previously registered listener; no-op if absent. Thread-safe.
     *
     * @param listener listener (never {@code null})
     * @throws NullPointerException if {@code listener} is null
     * @since 1.0.0
     */
    public static void removeEventListener(UniLoginEventListener listener) {
        ApiGateway.require();
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        ApiGateway.backend().removeEventListener(listener);
    }

    /**
     * Registers a premium verifier. An existing provider with the same id is replaced with a WARN.
     * No-op on 1.6.4.
     *
     * @param verifier verifier (never {@code null})
     * @throws NullPointerException if {@code verifier} is null
     * @throws IllegalArgumentException if the provider id is null/empty/contains control characters
     * @since 1.0.0
     */
    public static void registerPremiumVerifier(PremiumVerifier verifier) {
        ApiGateway.require();
        if (verifier == null) {
            throw new NullPointerException("verifier");
        }
        ApiGateway.backend().registerPremiumVerifier(verifier);
    }

    /**
     * Removes a premium verifier by provider id; no-op when absent.
     *
     * @param providerId provider id (never {@code null})
     * @throws NullPointerException if {@code providerId} is null
     * @since 1.0.0
     */
    public static void unregisterPremiumVerifier(String providerId) {
        ApiGateway.require();
        if (providerId == null) {
            throw new NullPointerException("providerId");
        }
        ApiGateway.backend().unregisterPremiumVerifier(providerId);
    }
}
