package io.github.codfish789.unilogin.protocol;

import java.nio.charset.StandardCharsets;

/**
 * Protocol v1 constants shared by the wire codec, server state machine and client.
 */
public final class Protocol {
    public static final int VERSION = 1;
    public static final byte[] MAGIC = {'U', 'L', 'G', 'N'};
    public static final String CHANNEL_NAMESPACE = "unilogin";
    public static final String CHANNEL_PATH = "auth";
    public static final String CHANNEL_NAME = "unilogin:auth";
    public static final byte[] AAD_LABEL = "unilogin:auth:v1".getBytes(StandardCharsets.US_ASCII);

    // message types / transport discriminators
    public static final int S2C_AUTH_CHALLENGE = 0x01;
    public static final int S2C_MODE_STATE = 0x02;
    public static final int S2C_OPEN_GUI = 0x03;
    public static final int S2C_AUTH_RESULT = 0x04;
    public static final int S2C_KICK = 0x05;
    public static final int S2C_ERROR = 0x06;
    public static final int C2S_CLIENT_HELLO = 0x11;
    public static final int C2S_MODE_SWITCH = 0x12;
    public static final int C2S_AUTH_SUBMIT = 0x13;

    public static final int[] ALL_TYPES = {
            S2C_AUTH_CHALLENGE, S2C_MODE_STATE, S2C_OPEN_GUI, S2C_AUTH_RESULT, S2C_KICK, S2C_ERROR,
            C2S_CLIENT_HELLO, C2S_MODE_SWITCH, C2S_AUTH_SUBMIT
    };

    public static final int HEADER_LEN = 7;
    public static final int HARD_MAX_APPFRAME_BYTES = 4096;
    public static final int MAX_USERNAME_BYTES = 48;
    public static final int MAX_PASSWORD_BYTES = 128;
    public static final int MIN_PASSWORD_LENGTH = 6;
    public static final int MAX_PASSWORD_LENGTH = 128;
    public static final int RSA_CIPHERTEXT_LEN = 256;
    public static final int GCM_TAG_LEN = 16;
    public static final int GCM_IV_LEN = 12;
    public static final int NONCE_LEN = 16;
    public static final int MIN_CIPHERTEXT_LEN = 45;   // 29 + 0 + 0 + 16
    public static final int MAX_CIPHERTEXT_LEN = 220;  // 29 + 48 + 128 + 16
    public static final int MAX_VIOLATIONS = 8;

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

    /** Hard safety charset for new passwords: 52 letters + 10 digits + 13 symbols = 75 chars. */
    public static final String HARD_CHARSET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-!@#%^&*+=?";
    public static final String DEFAULT_WHITELIST_REGEX = "^[A-Za-z0-9_.\\-!@#%^&*+=?]+$";

    public static final int MODE_GUI = 1;
    public static final int MODE_CHAT = 2;
    public static final int FORM_LOGIN = 1;
    public static final int FORM_REGISTER = 2;
    public static final int ACTION_LOGIN = 1;
    public static final int ACTION_REGISTER = 2;
    public static final int AUTH_METHOD_NONE = 0;
    public static final int AUTH_METHOD_PASSWORD = 1;
    public static final int AUTH_METHOD_PREMIUM_AUTO = 2;
    public static final int AUTH_METHOD_IP_SESSION = 3;
    public static final int AUTH_METHOD_FORCE_LOGIN = 4;

    private static final int[] KICK_SUBSET = {23, 24, 25, 26, 27, 28, 29, 31, 32, 33, 36, 37};
    private static final int[] ERROR_SUBSET = {13, 18, 20, 28, 29, 30, 33, 34, 35};
    private static final int[] AR_FORBIDDEN = {9, 25, 26, 30, 31, 32, 34, 35};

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

    private Protocol() {
    }

    public static boolean isKnownResultCode(int code) {
        return code >= 0 && code < NAMES.length;
    }

    public static String resultName(int code) {
        return code >= 0 && code < NAMES.length ? NAMES[code] : "UNKNOWN(" + code + ")";
    }

    public static boolean isKickReason(int code) {
        return contains(KICK_SUBSET, code);
    }

    public static boolean isErrorCode(int code) {
        return contains(ERROR_SUBSET, code);
    }

    public static boolean isAllowedAuthResultCode(int code) {
        return isKnownResultCode(code) && !contains(AR_FORBIDDEN, code);
    }

    public static boolean isClientToServerType(int type) {
        return type == C2S_CLIENT_HELLO || type == C2S_MODE_SWITCH || type == C2S_AUTH_SUBMIT;
    }

    public static boolean isServerToClientType(int type) {
        return type >= S2C_AUTH_CHALLENGE && type <= S2C_ERROR;
    }

    public static boolean isRegisteredType(int type) {
        for (int t : ALL_TYPES) {
            if (t == type) {
                return true;
            }
        }
        return false;
    }

    private static boolean contains(int[] arr, int v) {
        for (int x : arr) {
            if (x == v) {
                return true;
            }
        }
        return false;
    }
}
