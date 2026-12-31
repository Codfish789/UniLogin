package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.LogoutReason;

import java.util.UUID;

/** Dispatched after an authenticated player was logged out / reset and sessions revoked. */
public final class UniLoginLogoutEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final LogoutReason reason;

    public UniLoginLogoutEvent(long timestamp, UUID playerId, String username, LogoutReason reason) {
        super(timestamp);
        this.playerId = playerId;
        this.username = username;
        this.reason = reason;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public String getUsername() {
        return username;
    }

    public LogoutReason getReason() {
        return reason;
    }
}
