package io.github.codfish789.unilogin.core.protocol;

import io.github.codfish789.unilogin.api.AuthFailureReason;

/**
 * Protocol ResultCode values 0..37 (single enum shared by AR / KICK / ERROR).
 */
public final class ResultCode {
    public static final int OK = 0;
    public static final int ERR_INVALID_PASSWORD = 1;
    public static final int ERR_NOT_REGISTERED = 2;
    public static final int ERR_ALREADY_REGISTERED = 3;
    public static final int ERR_PASSWORD_TOO_SHORT = 4;
    public static final int ERR_PASSWORD_TOO_LONG = 5;
    public static final int ERR_PASSWORD_CHARSET = 6;
    public static final int ERR_PASSWORD_EQUALS_USERNAME = 7;
    public static final int ERR_PASSWORD_WEAK = 8;
    public static final int ERR_CONFIRM_MISMATCH = 9;
    public static final int ERR_USERNAME_MISMATCH = 10;
    public static final int ERR_RATE_LIMITED = 11;
    public static final int ERR_REQUEST_IN_FLIGHT = 12;
    public static final int ERR_SERVER_BUSY = 13;
    public static final int ERR_NONCE_INVALID = 14;
    public static final int ERR_NONCE_EXPIRED = 15;
    public static final int ERR_NONCE_REPLAYED = 16;
    public static final int ERR_DECRYPT_FAILED = 17;
    public static final int ERR_BAD_REQUEST = 18;
    public static final int ERR_UNSUPPORTED_ACTION = 19;
    public static final int ERR_ALREADY_AUTHENTICATED = 20;
    public static final int ERR_REGISTER_DISABLED = 21;
    public static final int ERR_REGISTER_IP_LIMIT = 22;
    public static final int ERR_ACCOUNT_TEMP_BANNED = 23;
    public static final int ERR_IP_TEMP_BANNED = 24;
    public static final int ERR_TOO_MANY_ATTEMPTS = 25;
    public static final int ERR_IDLE_TIMEOUT = 26;
    public static final int ERR_IDENTITY_CONFLICT = 27;
    public static final int ERR_STORAGE_UNAVAILABLE = 28;
    public static final int ERR_SHUTTING_DOWN = 29;
    public static final int ERR_PROTOCOL_VERSION = 30;
    public static final int ERR_PROTOCOL_VIOLATION = 31;
    public static final int ERR_ADMIN_DISCONNECT = 32;
    public static final int ERR_INTERNAL = 33;
    public static final int ERR_UNSUPPORTED_MESSAGE = 34;
    public static final int ERR_INVALID_STATE = 35;
    public static final int ERR_PREAUTH_DENIED = 36;
    public static final int ERR_RESTORE_FAILED = 37;

    private static final String[] NAMES = {
            "OK", "ERR_INVALID_PASSWORD", "ERR_NOT_REGISTERED", "ERR_ALREADY_REGISTERED",
            "ERR_PASSWORD_TOO_SHORT", "ERR_PASSWORD_TOO_LONG", "ERR_PASSWORD_CHARSET",
            "ERR_PASSWORD_EQUALS_USERNAME", "ERR_PASSWORD_WEAK", "ERR_CONFIRM_MISMATCH",
            "ERR_USERNAME_MISMATCH", "ERR_RATE_LIMITED", "ERR_REQUEST_IN_FLIGHT", "ERR_SERVER_BUSY",
            "ERR_NONCE_INVALID", "ERR_NONCE_EXPIRED", "ERR_NONCE_REPLAYED", "ERR_DECRYPT_FAILED",
            "ERR_BAD_REQUEST", "ERR_UNSUPPORTED_ACTION", "ERR_ALREADY_AUTHENTICATED",
            "ERR_REGISTER_DISABLED", "ERR_REGISTER_IP_LIMIT", "ERR_ACCOUNT_TEMP_BANNED",
            "ERR_IP_TEMP_BANNED", "ERR_TOO_MANY_ATTEMPTS", "ERR_IDLE_TIMEOUT", "ERR_IDENTITY_CONFLICT",
            "ERR_STORAGE_UNAVAILABLE", "ERR_SHUTTING_DOWN", "ERR_PROTOCOL_VERSION",
            "ERR_PROTOCOL_VIOLATION", "ERR_ADMIN_DISCONNECT", "ERR_INTERNAL", "ERR_UNSUPPORTED_MESSAGE",
            "ERR_INVALID_STATE", "ERR_PREAUTH_DENIED", "ERR_RESTORE_FAILED"
    };

    private static final String[] ERROR_KEY_SUFFIX = {
            "generic", "invalid_password", "not_registered", "already_registered", "password_too_short",
            "password_too_long", "password_charset", "password_equals_username", "password_weak",
            "confirm_mismatch", "username_mismatch", "rate_limited", "in_flight", "server_busy",
            "nonce_invalid", "nonce_expired", "nonce_replayed", "decrypt_failed", "bad_request",
            "unsupported_action", "already_authenticated", "register_disabled", "register_ip_limit",
            "account_temp_banned", "ip_temp_banned", "too_many_attempts", "idle_timeout",
            "identity_conflict", "storage_unavailable", "shutting_down", "protocol_version",
            "protocol_violation", "admin_disconnect", "internal_error", "unsupported_message",
            "invalid_state", "preauth_denied", "restore_failed"
    };

    private static final int[] KICK_SUBSET = {23, 24, 25, 26, 27, 28, 29, 31, 32, 33, 36, 37};
    private static final int[] ERROR_SUBSET = {13, 18, 20, 28, 29, 30, 33, 34, 35};

    private ResultCode() {
    }

    public static String name(int code) {
        return code >= 0 && code < NAMES.length ? NAMES[code] : ("UNKNOWN(" + code + ")");
    }

    /** i18n suffix for {@code unilogin.error.<suffix>}. */
    public static String errorKeySuffix(int code) {
        return code >= 0 && code < ERROR_KEY_SUFFIX.length ? ERROR_KEY_SUFFIX[code] : "generic";
    }

    public static String errorKey(int code) {
        return "unilogin.error." + errorKeySuffix(code);
    }

    public static boolean isKickable(int code) {
        return contains(KICK_SUBSET, code);
    }

    public static boolean isErrorable(int code) {
        return contains(ERROR_SUBSET, code);
    }

    /** AR allowed = {0..8,10..29,33,36,37}. */
    public static boolean isAuthResultAllowed(int code) {
        if (code < 0 || code > 37 || code == 9) {
            return false;
        }
        if (code == 30 || code == 31 || code == 32 || code == 34 || code == 35) {
            return false;
        }
        return code <= 29 || code == 33 || code == 36 || code == 37;
    }

    public static boolean isKnown(int code) {
        return code >= 0 && code < NAMES.length;
    }

    private static boolean contains(int[] values, int code) {
        for (int v : values) {
            if (v == code) {
                return true;
            }
        }
        return false;
    }

    /**
     * Maps a wire result code to an {@link AuthFailureReason}; codes not covered by the API return
     * {@link AuthFailureReason#OTHER}.
     *
     * @param code wire result code
     * @return API failure reason
     */
    public static AuthFailureReason toFailureReason(int code) {
        switch (code) {
            case ERR_INVALID_PASSWORD:
                return AuthFailureReason.INVALID_PASSWORD;
            case ERR_NOT_REGISTERED:
                return AuthFailureReason.NOT_REGISTERED;
            case ERR_ALREADY_REGISTERED:
                return AuthFailureReason.ALREADY_REGISTERED;
            case ERR_PASSWORD_TOO_SHORT:
            case ERR_PASSWORD_TOO_LONG:
            case ERR_PASSWORD_CHARSET:
            case ERR_PASSWORD_EQUALS_USERNAME:
            case ERR_PASSWORD_WEAK:
                return AuthFailureReason.PASSWORD_POLICY;
            case ERR_CONFIRM_MISMATCH:
                return AuthFailureReason.PASSWORD_MISMATCH;
            case ERR_USERNAME_MISMATCH:
                return AuthFailureReason.USERNAME_MISMATCH;
            case ERR_RATE_LIMITED:
                return AuthFailureReason.RATE_LIMITED;
            case ERR_REQUEST_IN_FLIGHT:
                return AuthFailureReason.IN_FLIGHT;
            case ERR_SERVER_BUSY:
                return AuthFailureReason.SERVER_BUSY;
            case ERR_ALREADY_AUTHENTICATED:
                return AuthFailureReason.ALREADY_AUTHENTICATED;
            case ERR_REGISTER_DISABLED:
                return AuthFailureReason.REGISTER_DISABLED;
            case ERR_REGISTER_IP_LIMIT:
                return AuthFailureReason.REGISTER_IP_LIMIT;
            case ERR_ACCOUNT_TEMP_BANNED:
                return AuthFailureReason.ACCOUNT_TEMP_BANNED;
            case ERR_IP_TEMP_BANNED:
                return AuthFailureReason.IP_TEMP_BANNED;
            case ERR_TOO_MANY_ATTEMPTS:
                return AuthFailureReason.TOO_MANY_ATTEMPTS;
            case ERR_IDLE_TIMEOUT:
                return AuthFailureReason.TIMEOUT;
            case ERR_IDENTITY_CONFLICT:
                return AuthFailureReason.IDENTITY_CONFLICT;
            case ERR_STORAGE_UNAVAILABLE:
                return AuthFailureReason.STORAGE_UNAVAILABLE;
            case ERR_SHUTTING_DOWN:
                return AuthFailureReason.SHUTTING_DOWN;
            case ERR_PREAUTH_DENIED:
                return AuthFailureReason.PREAUTH_DENIED;
            case ERR_RESTORE_FAILED:
                return AuthFailureReason.RESTORE_FAILED;
            case ERR_INTERNAL:
                return AuthFailureReason.INTERNAL_ERROR;
            default:
                return AuthFailureReason.OTHER;
        }
    }
}
