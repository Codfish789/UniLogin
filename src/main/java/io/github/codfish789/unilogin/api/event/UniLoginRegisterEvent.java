package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.RegistrationTrigger;

import java.util.UUID;

/**
 * Fired on the server main thread after a new account row has been created and committed: self
 * registration, administrator registration or premium auto-provision. Setting a first password on
 * an existing password-less account does not create an account and does not fire this event.
 * When the same flow also authenticates the player, this event is fired before
 * {@link UniLoginAuthSuccessEvent}.
 *
 * @since 1.0.0
 */
public final class UniLoginRegisterEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthSource authSource;
    private final RegistrationTrigger trigger;

    /**
     * Creates a registration event. Intended for UniLogin internals only.
     *
     * @param timestamp event time (epoch ms UTC)
     * @param playerId final GameProfile UUID, or {@code null} on 1.6.4 / offline admin registration
     * @param username canonical account name
     * @param authSource source of the new account
     * @param trigger what triggered the registration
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
     * Final GameProfile UUID of the player, or {@code null} on 1.6.4 or when the target is offline.
     *
     * @return player UUID or {@code null}
     * @since 1.0.0
     */
    public UUID getPlayerId() {
        return playerId;
    }

    /**
     * Canonical account name.
     *
     * @return account name
     * @since 1.0.0
     */
    public String getUsername() {
        return username;
    }

    /**
     * Source of the new account.
     *
     * @return auth source
     * @since 1.0.0
     */
    public AuthSource getAuthSource() {
        return authSource;
    }

    /**
     * What triggered the registration.
     *
     * @return registration trigger
     * @since 1.0.0
     */
    public RegistrationTrigger getTrigger() {
        return trigger;
    }

    @Override
    public String toString() {
        return "UniLoginRegisterEvent{player=" + username + ", source=" + authSource
                + ", trigger=" + trigger + "}";
    }
}
