package io.github.codfish789.unilogin.core.protocol;

/**
 * Parsed protocol message DTOs. Immutable; only protocol fields (never secrets beyond the
 * transient AuthSubmit ciphertext / parsed plaintext which the caller must clear).
 */
public final class Messages {
    private Messages() {
    }

    public static final class Challenge {
        public final byte[] nonce;
        public final byte[] rsaPublicKeyDer;
        public final int defaultUiMode;
        public final int challengeTtlSeconds;
        public final int authTimeoutSeconds;
        public final int remainingAttempts;
        public final int minPasswordLength;
        public final int maxPasswordLength;
        public final String whitelistRegex;
        public final String title;
        public final String welcome;

        public Challenge(byte[] nonce, byte[] rsaPublicKeyDer, int defaultUiMode, int challengeTtlSeconds,
                         int authTimeoutSeconds, int remainingAttempts, int minPasswordLength,
                         int maxPasswordLength, String whitelistRegex, String title, String welcome) {
            this.nonce = nonce;
            this.rsaPublicKeyDer = rsaPublicKeyDer;
            this.defaultUiMode = defaultUiMode;
            this.challengeTtlSeconds = challengeTtlSeconds;
            this.authTimeoutSeconds = authTimeoutSeconds;
            this.remainingAttempts = remainingAttempts;
            this.minPasswordLength = minPasswordLength;
            this.maxPasswordLength = maxPasswordLength;
            this.whitelistRegex = whitelistRegex;
            this.title = title;
            this.welcome = welcome;
        }
    }

    public static final class ModeState {
        public final int mode;
        public final int guiOpen;
        public final int reason;
        public final int remainingAuthTimeoutSeconds;

        public ModeState(int mode, int guiOpen, int reason, int remainingAuthTimeoutSeconds) {
            this.mode = mode;
            this.guiOpen = guiOpen;
            this.reason = reason;
            this.remainingAuthTimeoutSeconds = remainingAuthTimeoutSeconds;
        }
    }

    public static final class OpenGui {
        public final int form;
        public final int remainingAuthTimeoutSeconds;
        public final int reason;

        public OpenGui(int form, int remainingAuthTimeoutSeconds, int reason) {
            this.form = form;
            this.remainingAuthTimeoutSeconds = remainingAuthTimeoutSeconds;
            this.reason = reason;
        }
    }

    public static final class AuthResult {
        public final int action;
        public final long requestId;
        public final int code;
        public final int remainingAttempts;
        public final long retryAfterMs;
        public final long banRemainingMs;
        public final int authMethod;

        public AuthResult(int action, long requestId, int code, int remainingAttempts,
                          long retryAfterMs, long banRemainingMs, int authMethod) {
            this.action = action;
            this.requestId = requestId;
            this.code = code;
            this.remainingAttempts = remainingAttempts;
            this.retryAfterMs = retryAfterMs;
            this.banRemainingMs = banRemainingMs;
            this.authMethod = authMethod;
        }
    }

    public static final class Kick {
        public final int reason;
        public final long banRemainingMs;

        public Kick(int reason, long banRemainingMs) {
            this.reason = reason;
            this.banRemainingMs = banRemainingMs;
        }
    }

    public static final class Error {
        public final int code;
        public final int serverProtocolVersion;
        public final long retryAfterMs;

        public Error(int code, int serverProtocolVersion, long retryAfterMs) {
            this.code = code;
            this.serverProtocolVersion = serverProtocolVersion;
            this.retryAfterMs = retryAfterMs;
        }
    }

    public static final class ClientHello {
        public final int protocolVersion;
        public final String locale;
        public final int preferredUiMode;
        public final String clientModVersion;

        public ClientHello(int protocolVersion, String locale, int preferredUiMode, String clientModVersion) {
            this.protocolVersion = protocolVersion;
            this.locale = locale;
            this.preferredUiMode = preferredUiMode;
            this.clientModVersion = clientModVersion;
        }
    }

    public static final class ModeSwitch {
        public final int requestedMode;

        public ModeSwitch(int requestedMode) {
            this.requestedMode = requestedMode;
        }
    }

    /** Parsed encrypted submission (frame-level fields only; ciphertext is not decrypted here). */
    public static final class AuthSubmit {
        public final long requestId;
        public final byte[] rsaCiphertext;
        public final byte[] iv;
        public final byte[] ciphertext;

        public AuthSubmit(long requestId, byte[] rsaCiphertext, byte[] iv, byte[] ciphertext) {
            this.requestId = requestId;
            this.rsaCiphertext = rsaCiphertext;
            this.iv = iv;
            this.ciphertext = ciphertext;
        }
    }

    /** Parsed encrypted submission (frame-level fields only; ciphertext is not decrypted here). */
    public static final class Plaintext {
        public final byte[] nonce;
        public final long requestId;
        public final int action;
        public final String username;
        public final byte[] password;

        public Plaintext(byte[] nonce, long requestId, int action, String username, byte[] password) {
            this.nonce = nonce;
            this.requestId = requestId;
            this.action = action;
            this.username = username;
            this.password = password;
        }
    }
}
