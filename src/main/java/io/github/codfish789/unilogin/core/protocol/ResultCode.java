package io.github.codfish789.unilogin.core.protocol;

/**
 * Protocol v1 ResultCode values (single enum, 0-37) as defined in PROTOCOL.md section 4.
 */
public enum ResultCode {
    OK(0, "OK"),
    ERR_INVALID_PASSWORD(1, "ERR_INVALID_PASSWORD"),
    ERR_NOT_REGISTERED(2, "ERR_NOT_REGISTERED"),
    ERR_ALREADY_REGISTERED(3, "ERR_ALREADY_REGISTERED"),
    ERR_PASSWORD_TOO_SHORT(4, "ERR_PASSWORD_TOO_SHORT"),
    ERR_PASSWORD_TOO_LONG(5, "ERR_PASSWORD_TOO_LONG"),
    ERR_PASSWORD_CHARSET(6, "ERR_PASSWORD_CHARSET"),
    ERR_PASSWORD_EQUALS_USERNAME(7, "ERR_PASSWORD_EQUALS_USERNAME"),
    ERR_PASSWORD_WEAK(8, "ERR_PASSWORD_WEAK"),
    ERR_CONFIRM_MISMATCH(9, "ERR_CONFIRM_MISMATCH"),
    ERR_USERNAME_MISMATCH(10, "ERR_USERNAME_MISMATCH"),
    ERR_RATE_LIMITED(11, "ERR_RATE_LIMITED"),
    ERR_REQUEST_IN_FLIGHT(12, "ERR_REQUEST_IN_FLIGHT"),
    ERR_SERVER_BUSY(13, "ERR_SERVER_BUSY"),
    ERR_NONCE_INVALID(14, "ERR_NONCE_INVALID"),
    ERR_NONCE_EXPIRED(15, "ERR_NONCE_EXPIRED"),
    ERR_NONCE_REPLAYED(16, "ERR_NONCE_REPLAYED"),
    ERR_DECRYPT_FAILED(17, "ERR_DECRYPT_FAILED"),
    ERR_BAD_REQUEST(18, "ERR_BAD_REQUEST"),
    ERR_UNSUPPORTED_ACTION(19, "ERR_UNSUPPORTED_ACTION"),
    ERR_ALREADY_AUTHENTICATED(20, "ERR_ALREADY_AUTHENTICATED"),
    ERR_REGISTER_DISABLED(21, "ERR_REGISTER_DISABLED"),
    ERR_REGISTER_IP_LIMIT(22, "ERR_REGISTER_IP_LIMIT"),
    ERR_ACCOUNT_TEMP_BANNED(23, "ERR_ACCOUNT_TEMP_BANNED"),
    ERR_IP_TEMP_BANNED(24, "ERR_IP_TEMP_BANNED"),
    ERR_TOO_MANY_ATTEMPTS(25, "ERR_TOO_MANY_ATTEMPTS"),
    ERR_IDLE_TIMEOUT(26, "ERR_IDLE_TIMEOUT"),
    ERR_IDENTITY_CONFLICT(27, "ERR_IDENTITY_CONFLICT"),
    ERR_STORAGE_UNAVAILABLE(28, "ERR_STORAGE_UNAVAILABLE"),
    ERR_SHUTTING_DOWN(29, "ERR_SHUTTING_DOWN"),
    ERR_PROTOCOL_VERSION(30, "ERR_PROTOCOL_VERSION"),
    ERR_PROTOCOL_VIOLATION(31, "ERR_PROTOCOL_VIOLATION"),
    ERR_ADMIN_DISCONNECT(32, "ERR_ADMIN_DISCONNECT"),
    ERR_INTERNAL(33, "ERR_INTERNAL"),
    ERR_UNSUPPORTED_MESSAGE(34, "ERR_UNSUPPORTED_MESSAGE"),
    ERR_INVALID_STATE(35, "ERR_INVALID_STATE"),
    ERR_PREAUTH_DENIED(36, "ERR_PREAUTH_DENIED"),
    ERR_RESTORE_FAILED(37, "ERR_RESTORE_FAILED");

    private final int code;
    private final String symbol;

    ResultCode(int code, String symbol) {
        this.code = code;
        this.symbol = symbol;
    }

    public int code() {
        return code;
    }

    public String symbol() {
        return symbol;
    }

    public static ResultCode fromCode(int code) {
        for (ResultCode c : values()) {
            if (c.code == code) {
                return c;
            }
        }
        return null;
    }

    /**
     * Codes allowed in S2C_AUTH_RESULT: {0..8, 10..24, 27..29, 33, 36, 37} per PROTOCOL.md errata
     * (9, 25, 26, 30, 31, 32, 34, 35 are not AR codes).
     */
    public boolean allowedInAuthResult() {
        switch (this) {
            case ERR_CONFIRM_MISMATCH:
            case ERR_TOO_MANY_ATTEMPTS:
            case ERR_IDLE_TIMEOUT:
            case ERR_PROTOCOL_VERSION:
            case ERR_PROTOCOL_VIOLATION:
            case ERR_ADMIN_DISCONNECT:
            case ERR_UNSUPPORTED_MESSAGE:
            case ERR_INVALID_STATE:
                return false;
            default:
                return true;
        }
    }

    /** Codes allowed as S2C_KICK reason. */
    public boolean allowedInKick() {
        switch (this) {
            case ERR_ACCOUNT_TEMP_BANNED:
            case ERR_IP_TEMP_BANNED:
            case ERR_TOO_MANY_ATTEMPTS:
            case ERR_IDLE_TIMEOUT:
            case ERR_IDENTITY_CONFLICT:
            case ERR_STORAGE_UNAVAILABLE:
            case ERR_SHUTTING_DOWN:
            case ERR_PROTOCOL_VIOLATION:
            case ERR_ADMIN_DISCONNECT:
            case ERR_INTERNAL:
            case ERR_PREAUTH_DENIED:
            case ERR_RESTORE_FAILED:
                return true;
            default:
                return false;
        }
    }

    /** Codes allowed in S2C_ERROR. */
    public boolean allowedInError() {
        switch (this) {
            case ERR_SERVER_BUSY:
            case ERR_BAD_REQUEST:
            case ERR_ALREADY_AUTHENTICATED:
            case ERR_STORAGE_UNAVAILABLE:
            case ERR_SHUTTING_DOWN:
            case ERR_PROTOCOL_VERSION:
            case ERR_INTERNAL:
            case ERR_UNSUPPORTED_MESSAGE:
            case ERR_INVALID_STATE:
                return true;
            default:
                return false;
        }
    }
}
