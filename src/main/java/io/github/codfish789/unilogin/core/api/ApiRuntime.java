package io.github.codfish789.unilogin.core.api;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.UniLoginApiException;
import io.github.codfish789.unilogin.api.event.UniLoginEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Internal bridge between the stable public API classes and the running server implementation.
 * Not part of the public API.
 */
public final class ApiRuntime {
    private ApiRuntime() {
    }

    /** Platform-supplied read operations backing {@code UniLoginAPI}. */
    public interface ApiBackend {
        boolean isAuthenticated(UUID playerId);

        boolean isAuthenticatedByName(String username);

        boolean isRegistered(String username) throws UniLoginApiException;

        CompletableFuture<Boolean> isRegisteredAsync(String username);

        AuthSource getAuthSource(UUID playerId);

        AuthState getAuthState(UUID playerId);

        UUID getPlayerUuid(String username);
    }

    private static volatile ApiBackend backend;
    private static final CopyOnWriteArrayList<UniLoginEventListener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final ConcurrentHashMap<String, PremiumVerifier> VERIFIERS = new ConcurrentHashMap<>();

    public static void install(ApiBackend b) {
        backend = b;
    }

    public static void uninstall() {
        backend = null;
    }

    public static ApiBackend backendOrNull() {
        return backend;
    }

    public static ApiBackend requireBackend() {
        ApiBackend b = backend;
        if (b == null) {
            throw new UniLoginApiException("UniLogin API is not initialized");
        }
        return b;
    }

    public static void addListener(UniLoginEventListener listener) {
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        // Idempotent: keep one entry per listener instance.
        synchronized (LISTENERS) {
            for (UniLoginEventListener l : LISTENERS) {
                if (l == listener) {
                    return;
                }
            }
            LISTENERS.add(listener);
        }
    }

    public static void removeListener(UniLoginEventListener listener) {
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        LISTENERS.remove(listener);
    }

    public static void registerVerifier(PremiumVerifier verifier) {
        if (verifier == null) {
            throw new NullPointerException("verifier");
        }
        String id;
        try {
            id = verifier.id();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("verifier id() failed");
        }
        if (id == null || id.isEmpty() || id.length() > 64) {
            throw new IllegalArgumentException("invalid verifier id");
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                throw new IllegalArgumentException("invalid verifier id");
            }
        }
        VERIFIERS.put(id, verifier);
    }

    public static void unregisterVerifier(String providerId) {
        if (providerId == null) {
            throw new NullPointerException("providerId");
        }
        VERIFIERS.remove(providerId);
    }

    public static List<PremiumVerifier> verifiers() {
        return new ArrayList<>(VERIFIERS.values());
    }

    public static void clearVerifiers() {
        VERIFIERS.clear();
    }

    /**
     * Dispatches an event synchronously to the current listener snapshot. Listener exceptions are
     * caught and isolated; event dispatch must already be on the server main thread.
     */
    public static void dispatch(UniLoginEvent event) {
        for (UniLoginEventListener listener : LISTENERS) {
            try {
                listener.onUniLoginEvent(event);
            } catch (Throwable t) {
                // Listener failures never affect authentication. No secrets are in the event.
                System.err.println("[UniLogin] event listener " + listener.getClass().getName()
                        + " failed for " + event.getClass().getSimpleName() + ": " + t.getClass().getSimpleName());
            }
        }
    }
}
