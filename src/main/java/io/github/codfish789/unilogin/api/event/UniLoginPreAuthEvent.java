package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;

import java.util.UUID;

/**
 * Cancellable event dispatched before an authentication/registration grant decision.
 * Dispatched on the server main thread after the connection identity and submitted credential
 * were confirmed, but before password verification, account creation or any success write.
 * Setting {@link #setCancelled(boolean)} aborts the attempt with {@code ERR_PREAUTH_DENIED} (36),
 * does not count as a password failure and does not create/authenticate an account.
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
     * Internal constructor; created by the UniLogin core only.
     *
     * @param timestamp event time in epoch ms UTC
     * @param playerId final player UUID, or null on 1.6.4
     * @param username canonical connected player name
     * @param authSource expected resulting source
     * @param authMethod attempted authentication method
     * @param registrationAttempt true if this attempt creates a new account or sets a first password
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
     * Returns the player's final UUID.
     *
     * @return final UUID, or null on 1.6.4
     * @since 1.0.0
     */
    public UUID getPlayerId() {
        return playerId;
    }

    /**
     * Returns the canonical connected player name.
     *
     * @return canonical name (not lower-cased)
     * @since 1.0.0
     */
    public String getUsername() {
        return username;
    }

    /**
     * Returns the expected resulting account source for this attempt.
     *
     * @return expected source
     * @since 1.0.0
     */
    public AuthSource getAuthSource() {
        return authSource;
    }

    /**
     * Returns the authentication method being attempted.
     *
     * @return attempted method
     * @since 1.0.0
     */
    public AuthMethod getAuthMethod() {
        return authMethod;
    }

    /**
     * Whether this attempt would create a new account or set a first password.
     *
     * @return true for self/admin/premium auto provision or first-set-password attempts
     * @since 1.0.0
     */
    public boolean isRegistrationAttempt() {
        return registrationAttempt;
    }

    /**
     * Returns whether the attempt has been cancelled.
     *
     * @return true if a listener cancelled the attempt
     * @since 1.0.0
     */
    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * Cancels (or, before cancellation, leaves uncancelled) this attempt. Once cancelled the flag
     * cannot be reset during the same dispatch.
     *
     * @param cancelled true to abort the attempt
     * @since 1.0.0
     */
    public void setCancelled(boolean cancelled) {
        if (cancelled) {
            this.cancelled = true;
        }
    }
}
