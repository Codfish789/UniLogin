package io.github.codfish789.unilogin.core.protocol;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable protocol v1 message payloads (fields after the 7-byte appFrame header). The wire
 * layout is implemented exclusively in {@link WireCodec}. Byte arrays are defensively copied by
 * {@link WireCodec} when sent/received; callers must treat them as read-only.
 *
 * <p>Java 8 target: these were records in the reference 1.20.1 implementation; they are ordinary
 * final classes with the same constructor/accessor/equals/hashCode semantics.</p>
 */
public final class Messages {
    private Messages() {
    }

    private static boolean eq(byte[] a, byte[] b) {
        return Arrays.equals(a, b);
    }

    private static int hash(Object... values) {
        int h = 1;
        for (Object v : values) {
            if (v instanceof byte[]) {
                h = 31 * h + Arrays.hashCode((byte[]) v);
            } else {
                h = 31 * h + (v == null ? 0 : v.hashCode());
            }
        }
        return h;
    }

    /** S2C 0x01 authentication challenge. */
    public static final class Challenge {
        private final byte[] nonce;
        private final byte[] rsaPublicKeyDer;
        private final int defaultUiMode;
        private final int challengeTtlSeconds;
        private final int authTimeoutSeconds;
        private final int remainingAttempts;
        private final int minPasswordLength;
        private final int maxPasswordLength;
        private final String whitelistRegex;
        private final String title;
        private final String welcome;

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

        public byte[] nonce() { return nonce; }
        public byte[] rsaPublicKeyDer() { return rsaPublicKeyDer; }
        public int defaultUiMode() { return defaultUiMode; }
        public int challengeTtlSeconds() { return challengeTtlSeconds; }
        public int authTimeoutSeconds() { return authTimeoutSeconds; }
        public int remainingAttempts() { return remainingAttempts; }
        public int minPasswordLength() { return minPasswordLength; }
        public int maxPasswordLength() { return maxPasswordLength; }
        public String whitelistRegex() { return whitelistRegex; }
        public String title() { return title; }
        public String welcome() { return welcome; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Challenge)) return false;
            Challenge c = (Challenge) o;
            return defaultUiMode == c.defaultUiMode && challengeTtlSeconds == c.challengeTtlSeconds
                    && authTimeoutSeconds == c.authTimeoutSeconds && remainingAttempts == c.remainingAttempts
                    && minPasswordLength == c.minPasswordLength && maxPasswordLength == c.maxPasswordLength
                    && eq(nonce, c.nonce) && eq(rsaPublicKeyDer, c.rsaPublicKeyDer)
                    && Objects.equals(whitelistRegex, c.whitelistRegex) && Objects.equals(title, c.title)
                    && Objects.equals(welcome, c.welcome);
        }

        @Override
        public int hashCode() {
            return hash(nonce, rsaPublicKeyDer, defaultUiMode, challengeTtlSeconds, authTimeoutSeconds,
                    remainingAttempts, minPasswordLength, maxPasswordLength, whitelistRegex, title, welcome);
        }

        @Override
        public String toString() {
            return "Challenge{defaultUiMode=" + defaultUiMode + ", challengeTtlSeconds=" + challengeTtlSeconds
                    + ", remainingAttempts=" + remainingAttempts + "}";
        }
    }

    /** S2C 0x02 authoritative UI mode state. */
    public static final class ModeState {
        private final int mode;
        private final boolean guiOpen;
        private final int reason;
        private final int remainingAuthTimeoutSeconds;

        public ModeState(int mode, boolean guiOpen, int reason, int remainingAuthTimeoutSeconds) {
            this.mode = mode;
            this.guiOpen = guiOpen;
            this.reason = reason;
            this.remainingAuthTimeoutSeconds = remainingAuthTimeoutSeconds;
        }

        public int mode() { return mode; }
        public boolean guiOpen() { return guiOpen; }
        public int reason() { return reason; }
        public int remainingAuthTimeoutSeconds() { return remainingAuthTimeoutSeconds; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ModeState)) return false;
            ModeState m = (ModeState) o;
            return mode == m.mode && guiOpen == m.guiOpen && reason == m.reason
                    && remainingAuthTimeoutSeconds == m.remainingAuthTimeoutSeconds;
        }

        @Override
        public int hashCode() {
            return hash(mode, guiOpen, reason, remainingAuthTimeoutSeconds);
        }

        @Override
        public String toString() {
            return "ModeState{mode=" + mode + ", guiOpen=" + guiOpen + ", reason=" + reason
                    + ", remainingAuthTimeoutSeconds=" + remainingAuthTimeoutSeconds + "}";
        }
    }

    /** S2C 0x03 open authentication GUI. */
    public static final class OpenGui {
        private final int form;
        private final int remainingAuthTimeoutSeconds;
        private final int reason;

        public OpenGui(int form, int remainingAuthTimeoutSeconds, int reason) {
            this.form = form;
            this.remainingAuthTimeoutSeconds = remainingAuthTimeoutSeconds;
            this.reason = reason;
        }

        public int form() { return form; }
        public int remainingAuthTimeoutSeconds() { return remainingAuthTimeoutSeconds; }
        public int reason() { return reason; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof OpenGui)) return false;
            OpenGui g = (OpenGui) o;
            return form == g.form && remainingAuthTimeoutSeconds == g.remainingAuthTimeoutSeconds
                    && reason == g.reason;
        }

        @Override
        public int hashCode() {
            return hash(form, remainingAuthTimeoutSeconds, reason);
        }

        @Override
        public String toString() {
            return "OpenGui{form=" + form + ", remainingAuthTimeoutSeconds=" + remainingAuthTimeoutSeconds
                    + ", reason=" + reason + "}";
        }
    }

    /** S2C 0x04 authentication result. */
    public static final class AuthResult {
        private final int action;
        private final long requestId;
        private final int code;
        private final int remainingAttempts;
        private final int retryAfterMs;
        private final long banRemainingMs;
        private final int authMethod;

        public AuthResult(int action, long requestId, int code, int remainingAttempts, int retryAfterMs,
                          long banRemainingMs, int authMethod) {
            this.action = action;
            this.requestId = requestId;
            this.code = code;
            this.remainingAttempts = remainingAttempts;
            this.retryAfterMs = retryAfterMs;
            this.banRemainingMs = banRemainingMs;
            this.authMethod = authMethod;
        }

        public int action() { return action; }
        public long requestId() { return requestId; }
        public int code() { return code; }
        public int remainingAttempts() { return remainingAttempts; }
        public int retryAfterMs() { return retryAfterMs; }
        public long banRemainingMs() { return banRemainingMs; }
        public int authMethod() { return authMethod; }

        public boolean isOk() {
            return code == 0;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof AuthResult)) return false;
            AuthResult a = (AuthResult) o;
            return action == a.action && requestId == a.requestId && code == a.code
                    && remainingAttempts == a.remainingAttempts && retryAfterMs == a.retryAfterMs
                    && banRemainingMs == a.banRemainingMs && authMethod == a.authMethod;
        }

        @Override
        public int hashCode() {
            return hash(action, requestId, code, remainingAttempts, retryAfterMs, banRemainingMs, authMethod);
        }

        @Override
        public String toString() {
            return "AuthResult{action=" + action + ", requestId=" + requestId + ", code=" + code
                    + ", remainingAttempts=" + remainingAttempts + "}";
        }
    }

    /** S2C 0x05 pre-disconnect notification. */
    public static final class Kick {
        private final int reason;
        private final long banRemainingMs;

        public Kick(int reason, long banRemainingMs) {
            this.reason = reason;
            this.banRemainingMs = banRemainingMs;
        }

        public int reason() { return reason; }
        public long banRemainingMs() { return banRemainingMs; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Kick)) return false;
            Kick k = (Kick) o;
            return reason == k.reason && banRemainingMs == k.banRemainingMs;
        }

        @Override
        public int hashCode() {
            return hash(reason, banRemainingMs);
        }

        @Override
        public String toString() {
            return "Kick{reason=" + reason + ", banRemainingMs=" + banRemainingMs + "}";
        }
    }

    /** S2C 0x06 protocol/context-free error. */
    public static final class Error {
        private final int code;
        private final int serverProtocolVersion;
        private final int retryAfterMs;

        public Error(int code, int serverProtocolVersion, int retryAfterMs) {
            this.code = code;
            this.serverProtocolVersion = serverProtocolVersion;
            this.retryAfterMs = retryAfterMs;
        }

        public int code() { return code; }
        public int serverProtocolVersion() { return serverProtocolVersion; }
        public int retryAfterMs() { return retryAfterMs; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Error)) return false;
            Error e = (Error) o;
            return code == e.code && serverProtocolVersion == e.serverProtocolVersion
                    && retryAfterMs == e.retryAfterMs;
        }

        @Override
        public int hashCode() {
            return hash(code, serverProtocolVersion, retryAfterMs);
        }

        @Override
        public String toString() {
            return "Error{code=" + code + ", serverProtocolVersion=" + serverProtocolVersion
                    + ", retryAfterMs=" + retryAfterMs + "}";
        }
    }

    /** C2S 0x11 client capability hello. */
    public static final class ClientHello {
        private final String locale;
        private final int preferredUiMode;
        private final String clientModVersion;

        public ClientHello(String locale, int preferredUiMode, String clientModVersion) {
            this.locale = locale;
            this.preferredUiMode = preferredUiMode;
            this.clientModVersion = clientModVersion;
        }

        public String locale() { return locale; }
        public int preferredUiMode() { return preferredUiMode; }
        public String clientModVersion() { return clientModVersion; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ClientHello)) return false;
            ClientHello c = (ClientHello) o;
            return preferredUiMode == c.preferredUiMode && Objects.equals(locale, c.locale)
                    && Objects.equals(clientModVersion, c.clientModVersion);
        }

        @Override
        public int hashCode() {
            return hash(locale, preferredUiMode, clientModVersion);
        }

        @Override
        public String toString() {
            return "ClientHello{locale=" + locale + ", preferredUiMode=" + preferredUiMode
                    + ", clientModVersion=" + clientModVersion + "}";
        }
    }

    /** C2S 0x12 client requested UI mode switch. */
    public static final class ModeSwitch {
        private final int requestedMode;

        public ModeSwitch(int requestedMode) {
            this.requestedMode = requestedMode;
        }

        public int requestedMode() { return requestedMode; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ModeSwitch)) return false;
            return requestedMode == ((ModeSwitch) o).requestedMode;
        }

        @Override
        public int hashCode() {
            return hash(requestedMode);
        }

        @Override
        public String toString() {
            return "ModeSwitch{requestedMode=" + requestedMode + "}";
        }
    }

    /** C2S 0x13 encrypted credential submission. */
    public static final class AuthSubmit {
        private final long requestId;
        private final byte[] rsaCiphertext;
        private final byte[] iv;
        private final byte[] ciphertext;

        public AuthSubmit(long requestId, byte[] rsaCiphertext, byte[] iv, byte[] ciphertext) {
            this.requestId = requestId;
            this.rsaCiphertext = rsaCiphertext;
            this.iv = iv;
            this.ciphertext = ciphertext;
        }

        public long requestId() { return requestId; }
        public byte[] rsaCiphertext() { return rsaCiphertext; }
        public byte[] iv() { return iv; }
        public byte[] ciphertext() { return ciphertext; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof AuthSubmit)) return false;
            AuthSubmit a = (AuthSubmit) o;
            return requestId == a.requestId && eq(rsaCiphertext, a.rsaCiphertext) && eq(iv, a.iv)
                    && eq(ciphertext, a.ciphertext);
        }

        @Override
        public int hashCode() {
            return hash(requestId, rsaCiphertext, iv, ciphertext);
        }

        @Override
        public String toString() {
            return "AuthSubmit{requestId=" + requestId + "}";
        }
    }
}
