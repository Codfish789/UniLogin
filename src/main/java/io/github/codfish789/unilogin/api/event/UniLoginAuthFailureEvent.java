package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthFailureReason;
import io.github.codfish789.unilogin.api.AuthMethod;

import java.util.UUID;

/**
 * Dispatched after an authentication/registration attempt was rejected and any counter/state
 * updates committed, before the failure result or kick is sent. Contains no password or hash.
 *
 * @since 1.0.0
 */
public final class UniLoginAuthFailureEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthMethod authMethod;
    private final AuthFailureReason reason;
    private final int failedAttempts;
    private final long banRemainingMs;

    /**
     * Internal constructor; created by the UniLogin core only.
     *
     * @param timestamp event time in epoch ms UTC
     * @param playerId final player UUID, or null on 1.6.4
     * @param username canonical connected player name
     * @param authMethod attempted/expected method (PASSWORD when undeterminable)
     * @param reason failure category
     * @param failedAttempts account failure counter after this failure (0 when not applicable)
     * @param banRemainingMs remaining temporary ban in ms (0 when not banned)
     * @since 1.0.0
     */
    public UniLoginAuthFailureEvent(long timestamp, UUID playerId, String username, AuthMethod authMethod,
                                    AuthFailureReason reason, int failedAttempts, long banRemainingMs) {
        super(timestamp);
        this.playerId = playerId;
        this.username = username;
        this.authMethod = authMethod;
        this.reason = reason;
        this.failedAttempts = failedAttempts;
        this.banRemainingMs = banRemainingMs;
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
     * Returns the attempted/expected authentication method.
     *
     * @return method
     * @since 1.0.0
     */
    public AuthMethod getAuthMethod() {
        return authMethod;
    }

    /**
     * Returns the failure category.
     *
     * @return failure reason
     * @since 1.0.0
     */
    public AuthFailureReason getReason() {
        return reason;
    }

    /**
     * Returns the account failure counter after this failure, or 0 if not applicable.
     *
     * @return failed attempt count
     * @since 1.0.0
     */
    public int getFailedAttempts() {
        return failedAttempts;
    }

    /**
     * Returns the remaining temporary ban duration in milliseconds, or 0.
     *
     * @return remaining ban ms
     * @since 1.0.0
     */
    public long getBanRemainingMs() {
        return banRemainingMs;
    }
}
