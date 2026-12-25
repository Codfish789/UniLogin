package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.event.UniLoginEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.event.UniLoginPreAuthEvent;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Internal bridge between the public {@code UniLoginAPI} facade and the running server.
 * Also owns the listener list and the PremiumVerifier registry; all dispatch happens on
 * the server main thread.
 */
public final class ApiRegistry {

    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static final CopyOnWriteArrayList<UniLoginEventListener> LISTENERS =
            new CopyOnWriteArrayList<UniLoginEventListener>();
    private static final Object SPI_LOCK = new Object();
    private static final Map<String, PremiumVerifier> VERIFIERS = new LinkedHashMap<String, PremiumVerifier>();
    private static volatile Backend backend;
    private static volatile boolean active;

    private ApiRegistry() {
    }

    /** Internal read-only query surface implemented by the runtime. */
    public interface Backend {
        boolean isAuthenticated(UUID playerId);

        boolean isAuthenticatedByName(String usernameLower);

        /** Blocking read; must throw IllegalStateException when called on the server thread. */
        boolean isRegistered(String usernameLower);

        CompletableFuture<Boolean> isRegisteredAsync(String usernameLower);

        AuthSource getAuthSource(UUID playerId);

        AuthState getAuthState(UUID playerId);

        UUID getPlayerUuid(String username);
    }

    public static void install(Backend b) {
        backend = b;
        active = true;
    }

    public static void uninstall() {
        active = false;
        backend = null;
    }

    public static boolean isActive() {
        return active && backend != null;
    }

    public static Backend backend() {
        Backend b = backend;
        if (b == null || !active) {
            throw new IllegalStateException("UniLogin API is not initialized");
        }
        return b;
    }

    public static void addListener(UniLoginEventListener listener) {
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        synchronized (LISTENERS) {
            if (!LISTENERS.contains(listener)) {
                LISTENERS.add(listener);
            }
        }
    }

    public static void removeListener(UniLoginEventListener listener) {
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        LISTENERS.remove(listener);
    }

    public static int listenerCount() {
        return LISTENERS.size();
    }

    /**
     * Dispatch a non-cancellable event synchronously. Listener exceptions are isolated;
     * later listeners still run. Returns number of listeners invoked.
     */
    public static int dispatch(UniLoginEvent event) {
        if (event == null) {
            return 0;
        }
        int invoked = 0;
        for (UniLoginEventListener l : LISTENERS) {
            invoked++;
            try {
                l.onUniLoginEvent(event);
            } catch (Throwable t) {
                LOG.warn("UniLogin event listener {} threw {} while handling {} (isolated)",
                        l.getClass().getName(), t.getClass().getSimpleName(), event.getClass().getSimpleName());
            }
        }
        return invoked;
    }

    /**
     * Dispatch a cancellable PreAuth event synchronously. Stops calling listeners as soon
     * as the event is cancelled. Returns true when cancelled.
     */
    public static boolean dispatchPreAuth(UniLoginPreAuthEvent event) {
        for (UniLoginEventListener l : LISTENERS) {
            try {
                l.onUniLoginEvent(event);
            } catch (Throwable t) {
                LOG.warn("UniLogin PreAuth listener {} threw {} (isolated)",
                        l.getClass().getName(), t.getClass().getSimpleName());
            }
            if (event.isCancelled()) {
                return true;
            }
        }
        return event.isCancelled();
    }

    /** Register/replace a verifier; validates the provider id per API.md section 8. */
    public static void registerVerifier(PremiumVerifier verifier) {
        if (verifier == null) {
            throw new NullPointerException("verifier");
        }
        String id = verifier.id();
        if (id == null || id.isEmpty() || id.length() > 64 || !id.matches("^[a-z0-9._-]+$")) {
            throw new IllegalArgumentException("invalid PremiumVerifier id");
        }
        synchronized (SPI_LOCK) {
            if (VERIFIERS.containsKey(id)) {
                LOG.warn("UniLogin: PremiumVerifier id '{}' replaced by a new provider", id);
            }
            VERIFIERS.put(id, verifier);
        }
    }

    public static void unregisterVerifier(String providerId) {
        if (providerId == null) {
            throw new NullPointerException("providerId");
        }
        synchronized (SPI_LOCK) {
            VERIFIERS.remove(providerId);
        }
    }

    public static List<PremiumVerifier> verifierSnapshot() {
        synchronized (SPI_LOCK) {
            return new ArrayList<PremiumVerifier>(VERIFIERS.values());
        }
    }

    /** Test hook: clears listeners and verifiers. */
    public static void resetForTests() {
        LISTENERS.clear();
        synchronized (SPI_LOCK) {
            VERIFIERS.clear();
        }
    }
}
