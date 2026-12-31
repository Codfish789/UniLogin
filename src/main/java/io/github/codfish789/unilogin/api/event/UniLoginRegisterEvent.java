package io.github.codfish789.unilogin.api.event;

import java.util.UUID;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.RegistrationTrigger;

/**
 * Fired after a new account row has been committed (self registration, administrator registration
 * or automatic premium provisioning). Fired before {@link UniLoginAuthSuccessEvent}. Setting a
 * first password on an existing premium account does not fire this event.
 *
 * @since 1.0.0
 */
public final class UniLoginRegisterEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthSource authSource;
    private final RegistrationTrigger trigger;

    /**
     * Creates an event (implementation detail; third-party code must not construct events).
     *
     * @param playerId player UUID (may be {@code null} for offline admin registration)
     * @param username canonical username
     * @param authSource account source
     * @param trigger registration trigger
     * @since 1.0.0
     */
    public UniLoginRegisterEvent(UUID playerId, String username, AuthSource authSource,
                                 RegistrationTrigger trigger) {
        this.playerId = playerId;
        this.username = username;
        this.authSource = authSource;
        this.trigger = trigger;
    }

    /** @return player UUID or {@code null} @since 1.0.0 */
    public UUID getPlayerId() {
        return playerId;
    }

    /** @return canonical username @since 1.0.0 */
    public String getUsername() {
        return username;
    }

    /** @return account auth source @since 1.0.0 */
    public AuthSource getAuthSource() {
        return authSource;
    }

    /** @return registration trigger @since 1.0.0 */
    public RegistrationTrigger getTrigger() {
        return trigger;
    }
}
