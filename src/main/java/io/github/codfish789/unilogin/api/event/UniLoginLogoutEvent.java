package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.LogoutReason;

import java.util.UUID;

/**
 * Fired on the server main thread when an authenticated player is logged out/reset: after the
 * session revocation has been committed and the state switched back, before any kick. Plain
 * disconnects, timeouts and kicks do not fire this event.
 *
 * @since 1.0.0
 */
public final class UniLoginLogoutEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final LogoutReason reason;

    /**
     * Creates a logout event. Intended for UniLogin internals only.
     *
     * @param timestamp event time (epoch ms UTC)
     * @param playerId final GameProfile UUID, or {@code null} on 1.6.4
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
     * Why the player was logged out.
     *
     * @return logout reason
     * @since 1.0.0
     */
    public LogoutReason getReason() {
        return reason;
    }

    @Override
    public String toString() {
        return "UniLoginLogoutEvent{player=" + username + ", reason=" + reason + "}";
    }
}
