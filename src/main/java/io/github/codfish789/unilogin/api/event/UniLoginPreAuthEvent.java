package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;

import java.util.UUID;

/**
 * Fired on the server main thread before every authentication/registration/first-password/auto-pass/
 * force-login grant decision. Any listener may cancel the attempt by calling
 * {@link #setCancelled(boolean)} with {@code true}; cancellation is irrevocable for the current
 * dispatch. A cancelled attempt performs no hash verification, no account/session write and grants
 * nothing; an {@link UniLoginAuthFailureEvent} with reason
 * {@link io.github.codfish789.unilogin.api.AuthFailureReason#PREAUTH_DENIED} follows and the client
 * receives {@code ERR_PREAUTH_DENIED} (36).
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
     * Creates a pre-authentication event. Intended for UniLogin internals only.
     *
     * @param timestamp event time (epoch ms UTC)
     * @param playerId final GameProfile UUID, or {@code null} on 1.6.4
     * @param username canonical player name
     * @param authSource expected account source
     * @param authMethod authentication method being attempted
     * @param registrationAttempt whether this attempt creates an account or sets a first password
     * @since 1.0.0
     */
    public UniLoginPreAuthEvent(long timestamp, UUID playerId, String username, AuthSource authSource,
                                AuthMethod authMethod, boolean registrationAttempt) {
        super(timestamp);
        this.playerId = playerId;
        this.username = username;
        this.authSource = authSource;
        this.authMethod = authMethod;
        this.registrationAttempt = registrationAttempt;
    }

    /**
     * Final GameProfile UUID of the player, or {@code null} on 1.6.4.
     *
     * @return player UUID or {@code null}
     * @since 1.0.0
     */
    public UUID getPlayerId() {
        return playerId;
    }

    /**
     * Canonical display name of the player for this connection (not lower-cased).
     *
     * @return player name
     * @since 1.0.0
     */
    public String getUsername() {
        return username;
    }

    /**
     * Expected account source for this grant decision.
     *
     * @return auth source
     * @since 1.0.0
     */
    public AuthSource getAuthSource() {
        return authSource;
    }

    /**
     * Authentication method being attempted.
     *
     * @return auth method
     * @since 1.0.0
     */
    public AuthMethod getAuthMethod() {
        return authMethod;
    }

    /**
     * Whether this attempt would create a new account or set the first password of an existing
     * password-less account.
     *
     * @return {@code true} for registration/first-password attempts
     * @since 1.0.0
     */
    public boolean isRegistrationAttempt() {
        return registrationAttempt;
    }

    /**
     * Whether the attempt has been cancelled.
     *
     * @return cancellation flag
     * @since 1.0.0
     */
    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * Requests cancellation of this attempt. Once set to {@code true}, the flag cannot be cleared
     * during the current dispatch ({@code setCancelled(false)} after cancellation is ignored).
     *
     * @param cancelled {@code true} to cancel
     * @since 1.0.0
     */
    public void setCancelled(boolean cancelled) {
        if (cancelled) {
            this.cancelled = true;
        }
        // setCancelled(false) never restores a cancelled attempt.
    }

    @Override
    public String toString() {
        return "UniLoginPreAuthEvent{player=" + username + ", method=" + authMethod
                + ", source=" + authSource + ", registration=" + registrationAttempt
                + ", cancelled=" + cancelled + "}";
    }
}
