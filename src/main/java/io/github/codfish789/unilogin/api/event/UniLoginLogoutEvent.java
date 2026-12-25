package io.github.codfish789.unilogin.api.event;

import java.util.UUID;

import io.github.codfish789.unilogin.api.LogoutReason;

/**
 * Fired after an authenticated player was logged out / reset. Not fired for ordinary disconnects or
 * timeouts.
 *
 * @since 1.0.0
 */
public final class UniLoginLogoutEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final LogoutReason reason;

    /**
     * Creates an event (implementation detail; third-party code must not construct events).
     *
     * @param playerId player UUID
     * @param username canonical username
     * @param reason logout reason
     * @since 1.0.0
     */
    public UniLoginLogoutEvent(UUID playerId, String username, LogoutReason reason) {
        this.playerId = playerId;
        this.username = username;
        this.reason = reason;
    }

    /** @return player UUID @since 1.0.0 */
    public UUID getPlayerId() {
        return playerId;
    }

    /** @return canonical username @since 1.0.0 */
    public String getUsername() {
        return username;
    }

    /** @return logout reason @since 1.0.0 */
    public LogoutReason getReason() {
        return reason;
    }
}
