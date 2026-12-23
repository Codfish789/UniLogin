package io.github.codfish789.unilogin.core.protocol;

import java.nio.charset.StandardCharsets;

/**
 * Protocol v1 constants (PROTOCOL.md).
 */
public final class Protocol {
    public static final int VERSION = 1;
    public static final byte[] MAGIC = {'U', 'L', 'G', 'N'};
    public static final byte[] AAD_LABEL = "unilogin:auth:v1".getBytes(StandardCharsets.US_ASCII);
    public static final String CHANNEL_NAMESPACE = "unilogin";
    public static final String CHANNEL_PATH = "auth";
    public static final String CHANNEL = "unilogin:auth";

    public static final int S2C_AUTH_CHALLENGE = 0x01;
    public static final int S2C_MODE_STATE = 0x02;
    public static final int S2C_OPEN_GUI = 0x03;
    public static final int S2C_AUTH_RESULT = 0x04;
    public static final int S2C_KICK = 0x05;
    public static final int S2C_ERROR = 0x06;
    public static final int C2S_CLIENT_HELLO = 0x11;
    public static final int C2S_MODE_SWITCH = 0x12;
    public static final int C2S_AUTH_SUBMIT = 0x13;

    /** All registered transport discriminators / message types (9 values, exactly). */
    public static final int[] MESSAGE_TYPES = {
            S2C_AUTH_CHALLENGE, S2C_MODE_STATE, S2C_OPEN_GUI, S2C_AUTH_RESULT, S2C_KICK, S2C_ERROR,
            C2S_CLIENT_HELLO, C2S_MODE_SWITCH, C2S_AUTH_SUBMIT
    };

    public static final int HEADER_LENGTH = 7;
    public static final int HARD_MAX_FRAME = 4096;
    public static final int MAX_VIOLATIONS = 8;
    public static final int NONCE_LENGTH = 16;
    public static final int RSA_CIPHERTEXT_LENGTH = 256;
    public static final int AES_KEY_LENGTH = 16;
    public static final int IV_LENGTH = 12;
    public static final int GCM_TAG_LENGTH = 16;
    public static final int REQUEST_ID_LENGTH = 8;
    public static final int USERNAME_MAX_BYTES = 48;
    public static final int PASSWORD_MAX_BYTES = 128;
    public static final int PLAINTEXT_MIN = 29;
    public static final int PLAINTEXT_MAX = 204;
    public static final int CIPHERTEXT_MIN = 45;
    public static final int CIPHERTEXT_MAX = 220;
    public static final int AUTH_SUBMIT_BASE_LENGTH = 287;
    public static final int CHALLENGE_BASE_LENGTH = 39;
    public static final int CHALLENGE_MAX_LENGTH = 1447;

    public static final int UI_MODE_GUI = 1;
    public static final int UI_MODE_CHAT = 2;

    public static final int ACTION_LOGIN = 1;
    public static final int ACTION_REGISTER = 2;

    public static final int AUTH_METHOD_NONE = 0;
    public static final int AUTH_METHOD_PASSWORD = 1;
    public static final int AUTH_METHOD_PREMIUM_AUTO = 2;
    public static final int AUTH_METHOD_IP_SESSION = 3;
    public static final int AUTH_METHOD_FORCE_LOGIN = 4;

    // ModeState reasons
    public static final int REASON_UNSPECIFIED = 0;
    public static final int REASON_CLIENT_HELLO = 1;
    public static final int REASON_CLIENT_MODE_SWITCH = 2;
    public static final int REASON_COMMAND = 3;
    public static final int REASON_SERVER_DEFAULT = 4;
    public static final int REASON_REAUTH = 5;

    // OpenGui reasons
    public static final int GUI_REASON_INITIAL = 0;
    public static final int GUI_REASON_COMMAND = 1;
    public static final int GUI_REASON_CLIENT_REQUEST = 2;
    public static final int GUI_REASON_REAUTH = 3;

    // OpenGui forms
    public static final int FORM_LOGIN = 1;
    public static final int FORM_REGISTER = 2;

    private Protocol() {
    }

    public static boolean isS2C(int type) {
        return type >= S2C_AUTH_CHALLENGE && type <= S2C_ERROR;
    }

    public static boolean isC2S(int type) {
        return type >= C2S_CLIENT_HELLO && type <= C2S_AUTH_SUBMIT;
    }

    public static boolean isRegisteredType(int type) {
        return isS2C(type) || isC2S(type);
    }
}
