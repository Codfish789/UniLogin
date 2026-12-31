package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.LogoutReason;

import java.util.UUID;

/**
 * Dispatched after an authenticated player was logged out or reset: {@code /logout},
 * self-unregister, administrator unregister/reset, or administrator forced password change.
 * Not dispatched for plain disconnects, timeouts or kicks.
 *
 * @since 1.0.0
 */
public final class UniLoginLogoutEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final LogoutReason reason;

    /**
     * Internal constructor; created by the UniLogin core only.
     *
     * @param timestamp event time in epoch ms UTC
     * @param playerId final player UUID, or null on 1.6.4
     * @param username canonical player name
     * @param reason why the player was logged out
     * @since 1.0.0
     */
    public UniLoginLogoutEvent(long timestamp, UUID playerId, String username, LogoutReason reason) {
        super(timestamp);
        this.playerId = playerId;
        this.username = username;
        this.reason = reason;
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
     * Returns the logout reason.
     *
     * @return logout reason
     * @since 1.0.0
     */
    public LogoutReason getReason() {
        return reason;
    }
}
