package io.github.codfish789.unilogin.api.event;

import java.util.UUID;

import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;

/**
 * Fired before an authentication/registration/first-password/auto-pass decision is granted, on the
 * server main thread. A listener may cancel the attempt with {@link #setCancelled(boolean)}; the
 * attempt then fails with {@code ERR_PREAUTH_DENIED(36)} without counting a password failure.
 * Cancellation is final for this dispatch.
 *
 * @since 1.0.0
 */
public final class UniLoginPreAuthEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthSource authSource;
    private final AuthMethod authMethod;
    private final boolean registrationAttempt;
    private boolean cancelled;

    /**
     * Creates an event (implementation detail; third-party code must not construct events).
     *
     * @param playerId player UUID or {@code null} on 1.6.4
     * @param username canonical username
     * @param authSource expected resulting source
     * @param authMethod attempted method
     * @param registrationAttempt whether a new account/password will be created
     * @since 1.0.0
     */
    public UniLoginPreAuthEvent(UUID playerId, String username, AuthSource authSource,
                                AuthMethod authMethod, boolean registrationAttempt) {
        this.playerId = playerId;
        this.username = username;
        this.authSource = authSource;
        this.authMethod = authMethod;
        this.registrationAttempt = registrationAttempt;
    }

    /**
     * @return the player's final UUID, or {@code null} on 1.6.4
     * @since 1.0.0
     */
    public UUID getPlayerId() {
        return playerId;
    }

    /**
     * @return canonical (display) username of the connecting player
     * @since 1.0.0
     */
    public String getUsername() {
        return username;
    }

    /**
     * @return expected resulting auth source
     * @since 1.0.0
     */
    public AuthSource getAuthSource() {
        return authSource;
    }

    /**
     * @return authentication method of this attempt
     * @since 1.0.0
     */
    public AuthMethod getAuthMethod() {
        return authMethod;
    }

    /**
     * @return {@code true} if this attempt creates a new account or sets a first password
     * @since 1.0.0
     */
    public boolean isRegistrationAttempt() {
        return registrationAttempt;
    }

    /**
     * @return whether a listener cancelled this attempt
     * @since 1.0.0
     */
    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * Requests cancellation. Once {@code true}, the cancellation cannot be undone for this dispatch.
     *
     * @param cancelled {@code true} to deny the attempt
     * @since 1.0.0
     */
    public void setCancelled(boolean cancelled) {
        if (cancelled) {
            this.cancelled = true;
        }
    }
}
