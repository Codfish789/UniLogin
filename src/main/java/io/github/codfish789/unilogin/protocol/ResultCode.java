package io.github.codfish789.unilogin.protocol;

/**
 * UniLogin Protocol v1 result codes (u16, 0..37), shared by
 * {@code S2C_AUTH_RESULT.code}, {@code S2C_KICK.reason} and {@code S2C_ERROR.code}.
 *
 * <p>This enum is the single numeric authority for the Java implementation and mirrors
 * PROTOCOL.md section 4.</p>
 */
public enum ResultCode {
    OK(0),
    ERR_INVALID_PASSWORD(1),
    ERR_NOT_REGISTERED(2),
    ERR_ALREADY_REGISTERED(3),
    ERR_PASSWORD_TOO_SHORT(4),
    ERR_PASSWORD_TOO_LONG(5),
    ERR_PASSWORD_CHARSET(6),
    ERR_PASSWORD_EQUALS_USERNAME(7),
    ERR_PASSWORD_WEAK(8),
    /** Client-local only; the server MUST NOT send this code. */
    ERR_CONFIRM_MISMATCH(9),
    ERR_USERNAME_MISMATCH(10),
    ERR_RATE_LIMITED(11),
    ERR_REQUEST_IN_FLIGHT(12),
    ERR_SERVER_BUSY(13),
    ERR_NONCE_INVALID(14),
    ERR_NONCE_EXPIRED(15),
    ERR_NONCE_REPLAYED(16),
    ERR_DECRYPT_FAILED(17),
    ERR_BAD_REQUEST(18),
    ERR_UNSUPPORTED_ACTION(19),
    ERR_ALREADY_AUTHENTICATED(20),
    ERR_REGISTER_DISABLED(21),
    ERR_REGISTER_IP_LIMIT(22),
    ERR_ACCOUNT_TEMP_BANNED(23),
    ERR_IP_TEMP_BANNED(24),
    ERR_TOO_MANY_ATTEMPTS(25),
    ERR_IDLE_TIMEOUT(26),
    ERR_IDENTITY_CONFLICT(27),
    ERR_STORAGE_UNAVAILABLE(28),
    ERR_SHUTTING_DOWN(29),
    ERR_PROTOCOL_VERSION(30),
    ERR_PROTOCOL_VIOLATION(31),
    ERR_ADMIN_DISCONNECT(32),
    ERR_INTERNAL(33),
    ERR_UNSUPPORTED_MESSAGE(34),
    ERR_INVALID_STATE(35),
    ERR_PREAUTH_DENIED(36),
    ERR_RESTORE_FAILED(37);

    private static final ResultCode[] BY_CODE = new ResultCode[38];

    static {
        for (ResultCode c : values()) {
            BY_CODE[c.code] = c;
        }
    }

    private final int code;

    ResultCode(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    /** @return the matching code, or {@code null} for a reserved/unknown numeric value. */
    public static ResultCode fromCode(int code) {
        if (code < 0 || code >= BY_CODE.length) {
            return null;
        }
        return BY_CODE[code];
    }

    /** Codes allowed in {@code S2C_KICK.reason}. */
    public boolean isKickCode() {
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

    /** Codes allowed in {@code S2C_ERROR.code}. */
    public boolean isErrorFrameCode() {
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

    /**
     * Codes allowed in {@code S2C_AUTH_RESULT.code}: {0..8, 10..24, 27..29, 33, 36, 37}.
     * 25/26 are KICK-only and 9 is client-local; the server must never send them in an AR.
     */
    public boolean isAuthResultCode() {
        if (code >= 0 && code <= 8) {
            return true;
        }
        if (code >= 10 && code <= 24) {
            return true;
        }
        if (code >= 27 && code <= 29) {
            return true;
        }
        return this == ERR_INTERNAL || this == ERR_PREAUTH_DENIED || this == ERR_RESTORE_FAILED;
    }
}
