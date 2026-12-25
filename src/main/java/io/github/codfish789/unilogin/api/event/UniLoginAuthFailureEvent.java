package io.github.codfish789.unilogin.api.event;

import java.util.UUID;

import io.github.codfish789.unilogin.api.AuthFailureReason;
import io.github.codfish789.unilogin.api.AuthMethod;

/**
 * Fired when an authentication/registration attempt is rejected (after state/counter processing,
 * before the failure result or kick is sent). Never contains password material.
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
     * Creates an event (implementation detail; third-party code must not construct events).
     *
     * @param playerId player UUID
     * @param username canonical username
     * @param authMethod attempted method
     * @param reason failure category
     * @param failedAttempts account failure count after this attempt (0 when not applicable)
     * @param banRemainingMs remaining temporary ban in milliseconds (0 when no ban)
     * @since 1.0.0
     */
    public UniLoginAuthFailureEvent(UUID playerId, String username, AuthMethod authMethod,
                                    AuthFailureReason reason, int failedAttempts, long banRemainingMs) {
        this.playerId = playerId;
        this.username = username;
        this.authMethod = authMethod;
        this.reason = reason;
        this.failedAttempts = failedAttempts;
        this.banRemainingMs = banRemainingMs;
    }

    /** @return player UUID @since 1.0.0 */
    public UUID getPlayerId() {
        return playerId;
    }

    /** @return canonical username @since 1.0.0 */
    public String getUsername() {
        return username;
    }

    /** @return attempted method @since 1.0.0 */
    public AuthMethod getAuthMethod() {
        return authMethod;
    }

    /** @return failure category @since 1.0.0 */
    public AuthFailureReason getReason() {
        return reason;
    }

    /** @return account failure count after this attempt @since 1.0.0 */
    public int getFailedAttempts() {
        return failedAttempts;
    }

    /** @return remaining ban milliseconds, or 0 @since 1.0.0 */
    public long getBanRemainingMs() {
        return banRemainingMs;
    }
}
