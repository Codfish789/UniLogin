package io.github.codfish789.unilogin.core.protocol;

/**
 * Immutable protocol v1 message payloads (fields after the 7-byte appFrame header). The wire
 * layout is implemented exclusively in {@link WireCodec}. Byte arrays are defensively copied by
 * {@link WireCodec} when sent/received; callers must treat them as read-only.
 */
public final class Messages {
    private Messages() {
    }

    /** S2C 0x01 authentication challenge. */
    public record Challenge(byte[] nonce, byte[] rsaPublicKeyDer, int defaultUiMode, int challengeTtlSeconds,
                            int authTimeoutSeconds, int remainingAttempts, int minPasswordLength,
                            int maxPasswordLength, String whitelistRegex, String title, String welcome) {
    }

    /** S2C 0x02 authoritative UI mode state. */
    public record ModeState(int mode, boolean guiOpen, int reason, int remainingAuthTimeoutSeconds) {
    }

    /** S2C 0x03 open authentication GUI. */
    public record OpenGui(int form, int remainingAuthTimeoutSeconds, int reason) {
    }

    /** S2C 0x04 authentication result. */
    public record AuthResult(int action, long requestId, int code, int remainingAttempts, int retryAfterMs,
                             long banRemainingMs, int authMethod) {
        public boolean isOk() {
            return code == 0;
        }
    }

    /** S2C 0x05 pre-disconnect notification. */
    public record Kick(int reason, long banRemainingMs) {
    }

    /** S2C 0x06 protocol/context-free error. */
    public record Error(int code, int serverProtocolVersion, int retryAfterMs) {
    }

    /** C2S 0x11 client capability hello. */
    public record ClientHello(String locale, int preferredUiMode, String clientModVersion) {
    }

    /** C2S 0x12 client requested UI mode switch. */
    public record ModeSwitch(int requestedMode) {
    }

    /** C2S 0x13 encrypted credential submission. */
    public record AuthSubmit(long requestId, byte[] rsaCiphertext, byte[] iv, byte[] ciphertext) {
    }
}
