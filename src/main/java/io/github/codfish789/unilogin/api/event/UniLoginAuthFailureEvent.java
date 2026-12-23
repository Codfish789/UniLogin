package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthFailureReason;
import io.github.codfish789.unilogin.api.AuthMethod;

import java.util.UUID;

/**
 * Dispatched after a failed/rejected authentication or registration attempt. Never carries
 * a password, hash, salt, nonce or any other credential.
 */
public final class UniLoginAuthFailureEvent extends UniLoginEvent {
    private final UUID playerId;
    private final String username;
    private final AuthMethod authMethod;
    private final AuthFailureReason reason;
    private final int failedAttempts;
    private final long banRemainingMs;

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

    public UUID getPlayerId() {
        return playerId;
    }

    public String getUsername() {
        return username;
    }

    public AuthMethod getAuthMethod() {
        return authMethod;
    }

    public AuthFailureReason getReason() {
        return reason;
    }

    public int getFailedAttempts() {
        return failedAttempts;
    }

    public long getBanRemainingMs() {
        return banRemainingMs;
    }
}
