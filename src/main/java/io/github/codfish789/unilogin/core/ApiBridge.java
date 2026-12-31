package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.UniLoginApiException;
import io.github.codfish789.unilogin.api.event.UniLoginEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Internal bridge backing {@link io.github.codfish789.unilogin.api.UniLoginAPI}. Not public API.
 */
public final class ApiBridge {
    /** Internal callback surface implemented by the authentication manager. */
    public interface Backend {
        boolean isAuthenticated(UUID playerId);
        boolean isAuthenticatedByName(String usernameLower);
        boolean isRegistered(String usernameLower);
        CompletableFuture<Boolean> isRegisteredAsync(String usernameLower);
        AuthSource getAuthSource(UUID playerId);
        AuthState getAuthState(UUID playerId);
        UUID getPlayerUuid(String username);
        boolean isServerThread();
        void registerPremiumVerifier(PremiumVerifier verifier);
        void unregisterPremiumVerifier(String providerId);
    }

    private static final CopyOnWriteArrayList<UniLoginEventListener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final ConcurrentHashMap<String, PremiumVerifier> VERIFIERS = new ConcurrentHashMap<>();
    private static volatile Backend backend;

    private ApiBridge() {
    }

    /** Marks the API initialized with its backing implementation. */
    public static void install(Backend b) {
        backend = b;
    }

    /** Marks the API uninitialized (server stopping). */
    public static void uninstall() {
        backend = null;
    }

    public static boolean isInstalled() {
        return backend != null;
    }

    private static Backend require() {
        Backend b = backend;
        if (b == null) {
            throw new UniLoginApiException("UniLogin API is not initialized (server core not running)");
        }
        return b;
    }

    /** Unicode lower-case key with Locale.ROOT (no trim). */
    public static String lower(String username) {
        return username.toLowerCase(Locale.ROOT);
    }

    /** Validity check shared by API name queries: non-empty, lower length <= 32, no ASCII controls. */
    public static boolean isValidNameKey(String username) {
        if (username == null || username.isEmpty()) {
            return false;
        }
        String lower = lower(username);
        if (lower.length() > 32) {
            return false;
        }
        for (int i = 0; i < username.length(); i++) {
            char c = username.charAt(i);
            if (c == 0x7F || (c < 0x20)) {
                return false;
            }
        }
        return true;
    }

    public static boolean isAuthenticated(UUID id) {
        return require().isAuthenticated(id);
    }

    public static boolean isAuthenticatedByName(String username) {
        if (!isValidNameKey(username)) {
            return false;
        }
        return require().isAuthenticatedByName(lower(username));
    }

    public static boolean isRegistered(String username) {
        Backend b = require();
        if (!isValidNameKey(username)) {
            return false;
        }
        if (b.isServerThread()) {
            throw new IllegalStateException("isRegistered must not be called from the server main thread; use isRegisteredAsync");
        }
        return b.isRegistered(lower(username));
    }

    public static CompletableFuture<Boolean> isRegisteredAsync(String username) {
        Backend b = require();
        if (!isValidNameKey(username)) {
            return CompletableFuture.completedFuture(Boolean.FALSE);
        }
        return b.isRegisteredAsync(lower(username));
    }

    public static AuthSource getAuthSource(UUID id) {
        return require().getAuthSource(id);
    }

    public static AuthState getAuthState(UUID id) {
        return require().getAuthState(id);
    }

    public static UUID getPlayerUuid(String username) {
        Backend b = require();
        if (!isValidNameKey(username)) {
            return null;
        }
        return b.getPlayerUuid(username);
    }

    public static void addEventListener(UniLoginEventListener listener) {
        require();
        LISTENERS.addIfAbsent(listener);
    }

    public static void removeEventListener(UniLoginEventListener listener) {
        require();
        LISTENERS.remove(listener);
    }

    public static void registerPremiumVerifier(PremiumVerifier verifier) {
        require();
        String id = verifier.id();
        validateProviderId(id);
        VERIFIERS.put(id, verifier);
    }

    public static void unregisterPremiumVerifier(String providerId) {
        require();
        VERIFIERS.remove(providerId);
    }

    private static void validateProviderId(String id) {
        if (id == null || id.isEmpty() || id.length() > 64) {
            throw new IllegalArgumentException("provider id must be 1..64 characters");
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                throw new IllegalArgumentException("provider id must not contain control characters");
            }
        }
    }

    /** Snapshot of registered SPI verifiers (never null). */
    public static java.util.Collection<PremiumVerifier> premiumVerifiers() {
        return VERIFIERS.values();
    }

    /** Whether any SPI verifier is registered. */
    public static boolean hasPremiumVerifiers() {
        return !VERIFIERS.isEmpty();
    }

    /**
     * Dispatches an event synchronously on the calling (server main) thread. Listener exceptions are
     * caught and isolated; listeners are called in registration order on a snapshot.
     */
    public static void dispatch(UniLoginEvent event) {
        for (UniLoginEventListener listener : LISTENERS) {
            try {
                listener.onUniLoginEvent(event);
            } catch (Throwable t) {
                org.slf4j.LoggerFactory.getLogger("UniLogin").warn(
                        "UniLogin event listener {} threw {} while handling {} (isolated)",
                        listener.getClass().getName(), t.getClass().getName(), event.getClass().getSimpleName());
            }
        }
    }

    /** Clears listener and verifier registries (used when the server JVM stops / in tests). */
    public static void resetRegistries() {
        VERIFIERS.clear();
        LISTENERS.clear();
    }

    /** www form of the offline-derived UUID (v3) for the given raw name. */
    public static UUID offlineUuid(String username) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
    }
}
