package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.RegistrationTrigger;

import java.util.UUID;

/**
 * Dispatched after a new account row was created and committed via self-registration,
 * administrator registration or strongly-trusted premium auto-provisioning.
 * Not dispatched when an existing premium account sets its first password.
 *
 * @since 1.0.0
 */
public final class UniLoginRegisterEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthSource authSource;
    private final RegistrationTrigger trigger;

    /**
     * Internal constructor; created by the UniLogin core only.
     *
     * @param timestamp event time in epoch ms UTC
     * @param playerId final player UUID, or null on 1.6.4 or offline admin registration
     * @param username canonical player name
     * @param authSource source of the new account
     * @param trigger what created the account
     * @since 1.0.0
     */
    public UniLoginRegisterEvent(long timestamp, UUID playerId, String username, AuthSource authSource,
                                 RegistrationTrigger trigger) {
        super(timestamp);
        this.playerId = playerId;
        this.username = username;
        this.authSource = authSource;
        this.trigger = trigger;
    }

    /**
     * Returns the player's final UUID.
     *
     * @return final UUID, or null on 1.6.4 / offline admin registration
     * @since 1.0.0
     */
    public UUID getPlayerId() {
        return playerId;
    }

    /**
     * Returns the canonical player name.
     *
     * @return canonical name
     * @since 1.0.0
     */
    public String getUsername() {
        return username;
    }

    /**
     * Returns the new account's source.
     *
     * @return auth source
     * @since 1.0.0
     */
    public AuthSource getAuthSource() {
        return authSource;
    }

    /**
     * Returns the registration trigger.
     *
     * @return trigger
     * @since 1.0.0
     */
    public RegistrationTrigger getTrigger() {
        return trigger;
    }
}
