package io.github.codfish789.unilogin.core.protocol;

import java.nio.charset.StandardCharsets;

/**
 * Protocol v1 constants from docs/contracts/PROTOCOL.md. Frozen wire values.
 */
public final class ProtocolConstants {
    private ProtocolConstants() {
    }

    public static final int PROTOCOL_VERSION = 1;
    public static final String CHANNEL = "unilogin:auth";
    public static final String LEGACY_CHANNEL_1_6_4 = "unilogin";
    public static final byte[] MAGIC = {'U', 'L', 'G', 'N'};
    public static final byte[] AAD_LABEL = "unilogin:auth:v1".getBytes(StandardCharsets.US_ASCII);

    public static final int HEADER_LEN = 7;
    public static final int MAX_WIRE_ABS = 4096;
    public static final int MAX_INBOUND_DEFAULT = 4096;

    // Message types / transport discriminators.
    public static final int S2C_AUTH_CHALLENGE = 0x01;
    public static final int S2C_MODE_STATE = 0x02;
    public static final int S2C_OPEN_GUI = 0x03;
    public static final int S2C_AUTH_RESULT = 0x04;
    public static final int S2C_KICK = 0x05;
    public static final int S2C_ERROR = 0x06;
    public static final int C2S_CLIENT_HELLO = 0x11;
    public static final int C2S_MODE_SWITCH = 0x12;
    public static final int C2S_AUTH_SUBMIT = 0x13;

    // UI modes.
    public static final int UI_GUI = 1;
    public static final int UI_CHAT = 2;

    // ModeState reasons.
    public static final int MODE_REASON_UNSPECIFIED = 0;
    public static final int MODE_REASON_CLIENT_HELLO = 1;
    public static final int MODE_REASON_CLIENT_MODE_SWITCH = 2;
    public static final int MODE_REASON_COMMAND = 3;
    public static final int MODE_REASON_SERVER_DEFAULT = 4;
    public static final int MODE_REASON_REAUTH = 5;

    // OpenGui reasons.
    public static final int OPEN_REASON_INITIAL = 0;
    public static final int OPEN_REASON_COMMAND_LOGIN_GUI = 1;
    public static final int OPEN_REASON_CLIENT_REQUEST = 2;
    public static final int OPEN_REASON_REAUTH = 3;

    // Auth actions.
    public static final int ACTION_LOGIN = 1;
    public static final int ACTION_REGISTER = 2;

    // OpenGui forms.
    public static final int FORM_LOGIN = 1;
    public static final int FORM_REGISTER = 2;

    // Auth method values.
    public static final int AUTH_METHOD_NONE = 0;
    public static final int AUTH_METHOD_PASSWORD = 1;
    public static final int AUTH_METHOD_PREMIUM_AUTO = 2;
    public static final int AUTH_METHOD_IP_SESSION = 3;
    public static final int AUTH_METHOD_FORCE_LOGIN = 4;

    // Limits.
    public static final int RSA_MIN_DER = 256;
    public static final int RSA_MAX_DER = 512;
    public static final int RSA_CIPHERTEXT_LEN = 256;
    public static final int AES_KEY_LEN = 16;
    public static final int IV_LEN = 12;
    public static final int TAG_BITS = 128;
    public static final int TAG_LEN = 16;
    public static final int NONCE_LEN = 16;
    public static final int MIN_CT_LEN = 45;
    public static final int MAX_CT_LEN = 220;
    public static final int MIN_PLAINTEXT_LEN = 29;
    public static final int MAX_PLAINTEXT_LEN = 204;
    public static final int MIN_PASSWORD_LENGTH = 6;
    public static final int MAX_PASSWORD_LENGTH_CONFIG = 128;
    public static final int MAX_USERNAME_BYTES = 48;
    public static final int MAX_WHITELIST_BYTES = 256;
    public static final int MAX_TITLE_BYTES = 128;
    public static final int MAX_WELCOME_BYTES = 512;
    public static final int MAX_LOCALE_BYTES = 32;
    public static final int MIN_LOCALE_BYTES = 2;
    public static final int MAX_MOD_VERSION_BYTES = 32;
    public static final int MAX_RETRY_AFTER_MS = 5000;
    public static final int MAX_VIOLATIONS = 8;
    public static final int MAX_CHALLENGE_FRAME = 1447;
    public static final int MAX_AUTH_SUBMIT_FRAME = 507;

    public static boolean isS2C(int type) {
        return type >= S2C_AUTH_CHALLENGE && type <= S2C_ERROR;
    }

    public static boolean isC2S(int type) {
        return type == C2S_CLIENT_HELLO || type == C2S_MODE_SWITCH || type == C2S_AUTH_SUBMIT;
    }

    public static boolean isRegistered(int type) {
        return isS2C(type) || isC2S(type);
    }

    public static String typeName(int type) {
        switch (type) {
            case S2C_AUTH_CHALLENGE: return "S2C_AUTH_CHALLENGE";
            case S2C_MODE_STATE: return "S2C_MODE_STATE";
            case S2C_OPEN_GUI: return "S2C_OPEN_GUI";
            case S2C_AUTH_RESULT: return "S2C_AUTH_RESULT";
            case S2C_KICK: return "S2C_KICK";
            case S2C_ERROR: return "S2C_ERROR";
            case C2S_CLIENT_HELLO: return "C2S_CLIENT_HELLO";
            case C2S_MODE_SWITCH: return "C2S_MODE_SWITCH";
            case C2S_AUTH_SUBMIT: return "C2S_AUTH_SUBMIT";
            default: return "UNREGISTERED(0x" + Integer.toHexString(type) + ")";
        }
    }
}
