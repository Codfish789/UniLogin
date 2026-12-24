package io.github.codfish789.unilogin.api.event;

import java.util.UUID;

import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;

/**
 * Fired once per connection when the player first reaches {@code AUTHENTICATED}. Dispatched after
 * the database transaction committed and the in-memory state changed, before the success result is
 * sent. Never fired for {@link io.github.codfish789.unilogin.api.AuthState#EXEMPT} players.
 *
 * @since 1.0.0
 */
public final class UniLoginAuthSuccessEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthSource authSource;
    private final AuthMethod authMethod;

    /**
     * Creates an event (implementation detail; third-party code must not construct events).
     *
     * @param playerId player UUID
     * @param username canonical username
     * @param authSource resulting source
     * @param authMethod method used
     * @since 1.0.0
     */
    public UniLoginAuthSuccessEvent(UUID playerId, String username, AuthSource authSource, AuthMethod authMethod) {
        this.playerId = playerId;
        this.username = username;
        this.authSource = authSource;
        this.authMethod = authMethod;
    }

    /** @return player UUID @since 1.0.0 */
    public UUID getPlayerId() {
        return playerId;
    }

    /** @return canonical username @since 1.0.0 */
    public String getUsername() {
        return username;
    }

    /** @return resulting auth source @since 1.0.0 */
    public AuthSource getAuthSource() {
        return authSource;
    }

    /** @return authentication method @since 1.0.0 */
    public AuthMethod getAuthMethod() {
        return authMethod;
    }
}
