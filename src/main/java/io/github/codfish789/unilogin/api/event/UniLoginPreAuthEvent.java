package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;

import java.util.UUID;

/**
 * Cancellable pre-authorization hook, dispatched synchronously on the server main thread
 * before any grant decision (password verification / account creation / force-login).
 * Listeners must be fast and must not block or perform I/O. Once cancelled, it stays
 * cancelled for this dispatch.
 */
public final class UniLoginPreAuthEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthSource authSource;
    private final AuthMethod authMethod;
    private final boolean registrationAttempt;
    private volatile boolean cancelled;

    public UniLoginPreAuthEvent(long timestamp, UUID playerId, String username, AuthSource authSource,
                                AuthMethod authMethod, boolean registrationAttempt) {
        super(timestamp);
        this.playerId = playerId;
        this.username = username;
        this.authSource = authSource;
        this.authMethod = authMethod;
        this.registrationAttempt = registrationAttempt;
    }

    /** Final GameProfile UUID of the player (never null on 1.7.10+). */
    public UUID getPlayerId() {
        return playerId;
    }

    /** Canonical player name. */
    public String getUsername() {
        return username;
    }

    /** Expected account source for this attempt. */
    public AuthSource getAuthSource() {
        return authSource;
    }

    /** Authentication method being attempted. */
    public AuthMethod getAuthMethod() {
        return authMethod;
    }

    /** True when this attempt would create an account or set a first password. */
    public boolean isRegistrationAttempt() {
        return registrationAttempt;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * Cancel this attempt. Once true, later {@code setCancelled(false)} calls are ignored
     * (a cancellation cannot be undone by another listener).
     */
    public void setCancelled(boolean cancelled) {
        if (cancelled) {
            this.cancelled = true;
        }
    }
}
