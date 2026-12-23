package io.github.codfish789.unilogin.api;

import io.github.codfish789.unilogin.api.event.UniLoginEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.ApiRegistry;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * UniLogin public read-only API (API.md). All query methods are thread-safe and
 * non-blocking except {@link #isRegistered(String)}, which performs a blocking database
 * read and must not be called from the server main thread. No method can modify
 * authentication state and no sensitive data (passwords, hashes, salts, keys, session
 * tokens) is ever exposed.
 *
 * @since 1.0.0
 */
public final class UniLoginAPI {

    private UniLoginAPI() {
    }

    /**
     * Current API semantic version (always {@code "1.0.0"}). Callable from any thread at
     * any time, even before the server finishes initializing.
     *
     * @since 1.0.0
     */
    public static String getApiVersion() {
        return "1.0.0";
    }

    /**
     * Whether the online player with this final GameProfile UUID is currently usable
     * ({@code AUTHENTICATED} or {@code EXEMPT}). Non-blocking, thread-safe, memory only.
     * Unknown/offline UUIDs return false.
     *
     * @since 1.0.0
     */
    public static boolean isAuthenticated(UUID playerId) {
        if (playerId == null) {
            throw new NullPointerException("playerId");
        }
        return backend().isAuthenticated(playerId);
    }

    /**
     * Case-insensitive (Locale.ROOT lowercase) lookup of an online player's usable state.
     * Non-blocking, thread-safe. Invalid/unknown names return false.
     *
     * @since 1.0.0
     */
    public static boolean isAuthenticatedByName(String username) {
        if (username == null) {
            throw new NullPointerException("username");
        }
        String lower = normalize(username);
        return lower != null && backend().isAuthenticatedByName(lower);
    }

    /**
     * Whether an account row exists for the username (any auth source; online or not).
     * <b>Blocking</b> database read. Must not be called from the server main thread or the
     * client render thread: in that case {@link IllegalStateException} is thrown. Storage
     * failures throw {@link UniLoginApiException} (fail-closed; never silently false).
     * Invalid usernames return false. Callable only after UniLogin initialized.
     *
     * @since 1.0.0
     */
    public static boolean isRegistered(String username) {
        if (username == null) {
            throw new NullPointerException("username");
        }
        String lower = normalize(username);
        if (lower == null) {
            return false;
        }
        return backend().isRegistered(lower);
    }

    /**
     * Asynchronous variant of {@link #isRegistered(String)}: returns immediately and runs
     * the database read on the bounded authentication executor. Invalid usernames complete
     * with false. Storage failures complete exceptionally with
     * {@link UniLoginApiException}. Cancelling the future only cancels downstream
     * completion; it does not interrupt an already running JDBC query.
     *
     * @since 1.0.0
     */
    public static CompletableFuture<Boolean> isRegisteredAsync(String username) {
        if (username == null) {
            throw new NullPointerException("username");
        }
        String lower = normalize(username);
        if (lower == null) {
            return CompletableFuture.completedFuture(Boolean.FALSE);
        }
        try {
            return backend().isRegisteredAsync(lower);
        } catch (RuntimeException e) {
            CompletableFuture<Boolean> f = new CompletableFuture<Boolean>();
            f.completeExceptionally(e);
            return f;
        }
    }

    /**
     * Auth source of the online player's resolved account. Online with no account or
     * unknown/offline player returns {@link AuthSource#UNKNOWN}. Non-blocking, memory only.
     *
     * @since 1.0.0
     */
    public static AuthSource getAuthSource(UUID playerId) {
        if (playerId == null) {
            throw new NullPointerException("playerId");
        }
        return backend().getAuthSource(playerId);
    }

    /**
     * Authentication state of an online player. Not-online / unknown UUIDs return
     * {@link AuthState#UNAUTHENTICATED}. Non-blocking, thread-safe.
     *
     * @since 1.0.0
     */
    public static AuthState getAuthState(UUID playerId) {
        if (playerId == null) {
            throw new NullPointerException("playerId");
        }
        return backend().getAuthState(playerId);
    }

    /**
     * Stable UUID for a username: the online player's final GameProfile UUID if online,
     * otherwise the standard offline-derived UUID for the given string
     * ({@code UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(UTF_8))}).
     * Non-blocking; does not touch the database. Invalid/empty usernames return null.
     *
     * @since 1.0.0
     */
    public static UUID getPlayerUuid(String username) {
        if (username == null) {
            throw new NullPointerException("username");
        }
        String lower = normalize(username);
        if (lower == null) {
            return null;
        }
        UUID online = backend().getPlayerUuid(username);
        if (online != null) {
            return online;
        }
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Register a global event listener. Idempotent for the same listener instance;
     * thread-safe; null throws {@link NullPointerException}. Listeners run synchronously on
     * the server main thread and must return quickly without blocking or I/O.
     *
     * @since 1.0.0
     */
    public static void addEventListener(UniLoginEventListener listener) {
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        ApiRegistry.addListener(listener);
    }

    /**
     * Remove a previously registered listener; no-op when absent. Thread-safe; null throws
     * {@link NullPointerException}.
     *
     * @since 1.0.0
     */
    public static void removeEventListener(UniLoginEventListener listener) {
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        ApiRegistry.removeListener(listener);
    }

    /**
     * Register a strong-premium SPI verifier. An id collision replaces the previous value
     * and logs a warning. {@code id()} must be a lower-case [a-z0-9._-] string of at most
     * 64 characters; otherwise {@link IllegalArgumentException}. Null throws
     * {@link NullPointerException}. Thread-safe; applies to subsequent decisions.
     *
     * @since 1.0.0
     */
    public static void registerPremiumVerifier(PremiumVerifier verifier) {
        if (verifier == null) {
            throw new NullPointerException("verifier");
        }
        ApiRegistry.registerVerifier(verifier);
    }

    /**
     * Unregister a strong-premium SPI verifier by provider id; absent ids are a no-op.
     * Null throws {@link NullPointerException}.
     *
     * @since 1.0.0
     */
    public static void unregisterPremiumVerifier(String providerId) {
        if (providerId == null) {
            throw new NullPointerException("providerId");
        }
        ApiRegistry.unregisterVerifier(providerId);
    }

    private static ApiRegistry.Backend backend() {
        if (!ApiRegistry.isActive()) {
            throw new UniLoginApiException("UniLogin API is not initialized");
        }
        return ApiRegistry.backend();
    }

    /** Validate + Locale.ROOT lowercase; null for empty/too-long/control-character usernames. */
    static String normalize(String username) {
        if (username.isEmpty() || username.length() > 64) {
            return null;
        }
        for (int i = 0; i < username.length(); i++) {
            char c = username.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return null;
            }
        }
        String lower = username.toLowerCase(java.util.Locale.ROOT);
        if (lower.length() > 32) {
            return null;
        }
        return lower;
    }
}
