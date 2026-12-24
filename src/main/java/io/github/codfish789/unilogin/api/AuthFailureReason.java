package io.github.codfish789.unilogin.api;

/**
 * Failure categories reported through {@code UniLoginAuthFailureEvent}. Values map to protocol
 * {@code ResultCode} numbers where applicable.
 *
 * @since 1.0.0
 */
public enum AuthFailureReason {
    /** Password verification failed; counted toward account/IP failure counters. */
    INVALID_PASSWORD(1),
    /** Login attempted for an unregistered account. */
    NOT_REGISTERED(2),
    /** Registration attempted for an already registered account. */
    ALREADY_REGISTERED(3),
    /** Password policy rejection (too short/long, charset, equals username, weak). */
    PASSWORD_POLICY(4),
    /** Registration confirmation mismatch (command path only; protocol does not send code 9). */
    PASSWORD_MISMATCH(9),
    /** Submitted username does not match the connection identity. */
    USERNAME_MISMATCH(10),
    /** Submission arrived before the minimum submit interval elapsed. */
    RATE_LIMITED(11),
    /** Another verification is already in flight for this player. */
    IN_FLIGHT(12),
    /** Bounded auth/crypto queue is saturated. */
    SERVER_BUSY(13),
    /** Already authenticated. */
    ALREADY_AUTHENTICATED(20),
    /** Registration is disabled. */
    REGISTER_DISABLED(21),
    /** Per-IP registration limit reached. */
    REGISTER_IP_LIMIT(22),
    /** Account temporarily banned. */
    ACCOUNT_TEMP_BANNED(23),
    /** IP temporarily banned. */
    IP_TEMP_BANNED(24),
    /** Per-connection failure limit reached. */
    TOO_MANY_ATTEMPTS(25),
    /** Authentication timeout. */
    TIMEOUT(26),
    /** Premium/offline/unknown identity conflict. */
    IDENTITY_CONFLICT(27),
    /** Offline/unverified arrival collided with a premium-bound account. */
    PREMIUM_BOUND_OFFLINE(27),
    /** Storage unavailable; fail-closed. */
    STORAGE_UNAVAILABLE(28),
    /** Server is shutting down. */
    SHUTTING_DOWN(29),
    /** A third-party listener cancelled the PreAuth event. */
    PREAUTH_DENIED(36),
    /** Pending restore snapshot persistence/validation/restore failed. */
    RESTORE_FAILED(37),
    /** Unexpected internal error (never exposes secrets). */
    INTERNAL_ERROR(33),
    /** Any other failure not mapped above. */
    OTHER(0);

    private final int resultCode;

    AuthFailureReason(int resultCode) {
        this.resultCode = resultCode;
    }

    /**
     * Representative protocol result code for this category.
     *
     * @return result code number (0 for {@link #OTHER})
     * @since 1.0.0
     */
    public int getResultCode() {
        return resultCode;
    }
}
