package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;

import java.util.UUID;

/**
 * Fired on the server main thread when a player (or connection) first enters
 * {@code AUTHENTICATED} in this connection: after the database transaction has committed and the
 * in-memory state has been switched, before the success result is sent. Not fired for
 * {@code EXEMPT} players and not fired twice for the same connection. If an account was created in
 * the same flow, {@link UniLoginRegisterEvent} is fired first.
 *
 * @since 1.0.0
 */
public final class UniLoginAuthSuccessEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthSource authSource;
    private final AuthMethod authMethod;

    /**
     * Creates an auth-success event. Intended for UniLogin internals only.
     *
     * @param timestamp event time (epoch ms UTC)
     * @param playerId final GameProfile UUID, or {@code null} on 1.6.4
     * @param username canonical player name
     * @param authSource account source after the successful flow
     * @param authMethod authentication method used
     * @since 1.0.0
     */
    public UniLoginAuthSuccessEvent(long timestamp, UUID playerId, String username, AuthSource authSource,
                                    AuthMethod authMethod) {
        super(timestamp);
        this.playerId = playerId;
        this.username = username;
        this.authSource = authSource;
        this.authMethod = authMethod;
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
     * Canonical player name.
     *
     * @return player name
     * @since 1.0.0
     */
    public String getUsername() {
        return username;
    }

    /**
     * Account source after the successful flow.
     *
     * @return auth source
     * @since 1.0.0
     */
    public AuthSource getAuthSource() {
        return authSource;
    }

    /**
     * Authentication method that granted access.
     *
     * @return auth method
     * @since 1.0.0
     */
    public AuthMethod getAuthMethod() {
        return authMethod;
    }

    @Override
    public String toString() {
        return "UniLoginAuthSuccessEvent{player=" + username + ", method=" + authMethod
                + ", source=" + authSource + "}";
    }
}
