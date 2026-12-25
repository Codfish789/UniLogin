package io.github.codfish789.unilogin.api.event;

import io.github.codfish789.unilogin.api.AuthFailureReason;
import io.github.codfish789.unilogin.api.AuthMethod;

import java.util.UUID;

/**
 * Fired on the server main thread after an authentication/registration attempt has been rejected
 * and its state/counter processing has completed, before the failure result is sent or the player
 * is kicked. Never contains the password or any hash. See the API contract section 4.4 for the
 * exact trigger scope.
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
     * Creates an auth-failure event. Intended for UniLogin internals only.
     *
     * @param timestamp event time (epoch ms UTC)
     * @param playerId final GameProfile UUID, or {@code null} on 1.6.4
     * @param username canonical player name
     * @param authMethod attempted/expected method
     * @param reason failure reason category
     * @param failedAttempts account failure counter after this failure, or 0 if not applicable
     * @param banRemainingMs remaining temporary ban milliseconds, or 0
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
     * Attempted/expected authentication method.
     *
     * @return auth method
     * @since 1.0.0
     */
    public AuthMethod getAuthMethod() {
        return authMethod;
    }

    /**
     * Failure reason category.
     *
     * @return failure reason
     * @since 1.0.0
     */
    public AuthFailureReason getReason() {
        return reason;
    }

    /**
     * Account failure counter after this failure, or 0 when not applicable.
     *
     * @return failed attempt count
     * @since 1.0.0
     */
    public int getFailedAttempts() {
        return failedAttempts;
    }

    /**
     * Remaining temporary-ban milliseconds caused by or active during this failure, or 0.
     *
     * @return remaining ban time in milliseconds
     * @since 1.0.0
     */
    public long getBanRemainingMs() {
        return banRemainingMs;
    }

    @Override
    public String toString() {
        return "UniLoginAuthFailureEvent{player=" + username + ", reason=" + reason
                + ", method=" + authMethod + ", failedAttempts=" + failedAttempts
                + ", banRemainingMs=" + banRemainingMs + "}";
    }
}
