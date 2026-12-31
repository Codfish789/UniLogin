package io.github.codfish789.unilogin.api;

/**
 * Coarse authentication failure category carried by {@code UniLoginAuthFailureEvent}.
 * Protocol-level framing errors (nonce, decrypt, bad request, protocol version) do not raise failure events.
 *
 * @since 1.0.0
 */
public enum AuthFailureReason {
    /** Password mismatch (protocol code 1). */
    INVALID_PASSWORD,
    /** Login attempted for an unregistered account (code 2). */
    NOT_REGISTERED,
    /** Registration attempted for an existing account (code 3). */
    ALREADY_REGISTERED,
    /** New-password policy failure (codes 4-8). */
    PASSWORD_POLICY,
    /** Two registration passwords differ (code 9; command path only in v1). */
    PASSWORD_MISMATCH,
    /** Submitted username does not match the connection identity (code 10). */
    USERNAME_MISMATCH,
    /** Minimum submit interval not yet elapsed (code 11). */
    RATE_LIMITED,
    /** Another verification is already in flight (code 12). */
    IN_FLIGHT,
    /** Bounded auth/crypto pool saturated (code 13). */
    SERVER_BUSY,
    /** Already authenticated or exempt (code 20). */
    ALREADY_AUTHENTICATED,
    /** Registration is disabled (code 21). */
    REGISTER_DISABLED,
    /** Per-IP account limit reached (code 22). */
    REGISTER_IP_LIMIT,
    /** Account-level temporary ban (code 23; {@code banRemainingMs} valid). */
    ACCOUNT_TEMP_BANNED,
    /** IP-level temporary ban (code 24; {@code banRemainingMs} valid). */
    IP_TEMP_BANNED,
    /** Per-connection failure limit reached (code 25). */
    TOO_MANY_ATTEMPTS,
    /** Authentication timeout (code 26). */
    TIMEOUT,
    /** Premium/offline/unknown same-name conflict (code 27). */
    IDENTITY_CONFLICT,
    /** Offline arrival collided with a premium-bound account (code 27, specific reason). */
    PREMIUM_BOUND_OFFLINE,
    /** Storage unavailable; fail-closed (code 28). */
    STORAGE_UNAVAILABLE,
    /** Server is shutting down (code 29). */
    SHUTTING_DOWN,
    /** Cancelled by a {@code UniLoginPreAuthEvent} listener (code 36). */
    PREAUTH_DENIED,
    /** Pending-restore persistence/restore failed; fail-closed (code 37). */
    RESTORE_FAILED,
    /** Unexpected internal error (code 33). */
    INTERNAL_ERROR,
    /** Fallback for reasons not mapped to a specific category. */
    OTHER
}
