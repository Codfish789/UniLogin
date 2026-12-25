package io.github.codfish789.unilogin.core;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;

/**
 * Internal bridge implemented by the UniLogin server runtime and consumed by
 * {@link io.github.codfish789.unilogin.api.UniLoginAPI}. Not part of the public API.
 */
public interface ApiBackend {
    boolean isAuthenticated(UUID playerId);

    boolean isAuthenticatedByName(String username);

    boolean isRegistered(String username);

    CompletableFuture<Boolean> isRegisteredAsync(String username);

    AuthSource getAuthSource(UUID playerId);

    AuthState getAuthState(UUID playerId);

    UUID getPlayerUuid(String username);

    void addEventListener(UniLoginEventListener listener);

    void removeEventListener(UniLoginEventListener listener);

    void registerPremiumVerifier(PremiumVerifier verifier);

    void unregisterPremiumVerifier(String providerId);
}
