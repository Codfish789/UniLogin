package io.github.codfish789.unilogin.api;

/**
 * Reason category of a failed authentication/registration attempt, mapped from protocol
 * {@code ResultCode}. Multiple password policy codes collapse into {@link #PASSWORD_POLICY}.
 *
 * @since 1.0.0
 */
public enum AuthFailureReason {
    /** Wrong password (code 1); counted toward account and IP failure counters. */
    INVALID_PASSWORD,
    /** LOGIN for an account that does not exist (code 2). */
    NOT_REGISTERED,
    /** REGISTER for an account that already exists (code 3). */
    ALREADY_REGISTERED,
    /** Password policy failure: too short/long/charset/equals username/weak (codes 4-8). */
    PASSWORD_POLICY,
    /** Registration confirmation mismatch (code 9; client-local, reserved). */
    PASSWORD_MISMATCH,
    /** Submitted username does not match the connection identity (code 10). */
    USERNAME_MISMATCH,
    /** Submission rejected by the minimum submit interval (code 11). */
    RATE_LIMITED,
    /** Another verification is already in flight for this player (code 12). */
    IN_FLIGHT,
    /** Bounded authentication/crypto pool is saturated (code 13). */
    SERVER_BUSY,
    /** Already authenticated (code 20). */
    ALREADY_AUTHENTICATED,
    /** Registration is disabled (code 21). */
    REGISTER_DISABLED,
    /** Per-IP registration limit reached (code 22). */
    REGISTER_IP_LIMIT,
    /** Account is temporarily banned (code 23). */
    ACCOUNT_TEMP_BANNED,
    /** IP is temporarily banned (code 24). */
    IP_TEMP_BANNED,
    /** Too many password failures on this connection (code 25). */
    TOO_MANY_ATTEMPTS,
    /** Authentication timed out (code 26). */
    TIMEOUT,
    /** Premium/offline/unknown identity conflict (code 27). */
    IDENTITY_CONFLICT,
    /** Bound premium/unknown account hit by an offline arrival (code 27, distinct reason). */
    PREMIUM_BOUND_OFFLINE,
    /** Storage unavailable or write failed (code 28, Fail-Closed). */
    STORAGE_UNAVAILABLE,
    /** Server is shutting down (code 29). */
    SHUTTING_DOWN,
    /** A {@link io.github.codfish789.unilogin.api.event.UniLoginPreAuthEvent} listener cancelled the grant (code 36). */
    PREAUTH_DENIED,
    /** Pending save restore failed (code 37, Fail-Closed). */
    RESTORE_FAILED,
    /** Unexpected internal error (code 33). */
    INTERNAL_ERROR,
    /** Any other failure not mapped above (protocol-level errors 14-19, 30-32, 34-35). */
    OTHER;

    /**
     * Maps a protocol {@code ResultCode} numeric value to a failure reason.
     *
     * @param code protocol result code
     * @return mapped reason, or {@link #OTHER} if the code is not an authentication failure
     * @since 1.0.0
     */
    public static AuthFailureReason fromProtocolCode(int code) {
        switch (code) {
            case 1: return INVALID_PASSWORD;
            case 2: return NOT_REGISTERED;
            case 3: return ALREADY_REGISTERED;
            case 4:
            case 5:
            case 6:
            case 7:
            case 8: return PASSWORD_POLICY;
            case 9: return PASSWORD_MISMATCH;
            case 10: return USERNAME_MISMATCH;
            case 11: return RATE_LIMITED;
            case 12: return IN_FLIGHT;
            case 13: return SERVER_BUSY;
            case 20: return ALREADY_AUTHENTICATED;
            case 21: return REGISTER_DISABLED;
            case 22: return REGISTER_IP_LIMIT;
            case 23: return ACCOUNT_TEMP_BANNED;
            case 24: return IP_TEMP_BANNED;
            case 25: return TOO_MANY_ATTEMPTS;
            case 26: return TIMEOUT;
            case 27: return IDENTITY_CONFLICT;
            case 28: return STORAGE_UNAVAILABLE;
            case 29: return SHUTTING_DOWN;
            case 33: return INTERNAL_ERROR;
            case 36: return PREAUTH_DENIED;
            case 37: return RESTORE_FAILED;
            default: return OTHER;
        }
    }
}
