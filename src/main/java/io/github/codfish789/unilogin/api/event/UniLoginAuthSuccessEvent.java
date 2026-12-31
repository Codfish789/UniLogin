package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;

import java.util.UUID;

/**
 * Dispatched once when a connection enters {@code AUTHENTICATED} for the first time, after the
 * database transaction committed and the in-memory state changed, before the success result is sent.
 * Not dispatched for {@code EXEMPT} players, and not dispatched again until the player logs out
 * and authenticates anew.
 *
 * @since 1.0.0
 */
public final class UniLoginAuthSuccessEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthSource authSource;
    private final AuthMethod authMethod;

    /**
     * Internal constructor; created by the UniLogin core only.
     *
     * @param timestamp event time in epoch ms UTC
     * @param playerId final player UUID, or null on 1.6.4
     * @param username canonical connected player name
     * @param authSource resolved account source
     * @param authMethod method that succeeded
     * @since 1.0.0
     */
    public UniLoginAuthSuccessEvent(long timestamp, UUID playerId, String username,
                                    AuthSource authSource, AuthMethod authMethod) {
        super(timestamp);
        this.playerId = playerId;
        this.username = username;
        this.authSource = authSource;
        this.authMethod = authMethod;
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
     * Returns the canonical player name.
     *
     * @return canonical name
     * @since 1.0.0
     */
    public String getUsername() {
        return username;
    }

    /**
     * Returns the account source.
     *
     * @return auth source
     * @since 1.0.0
     */
    public AuthSource getAuthSource() {
        return authSource;
    }

    /**
     * Returns the successful authentication method.
     *
     * @return auth method
     * @since 1.0.0
     */
    public AuthMethod getAuthMethod() {
        return authMethod;
    }
}
