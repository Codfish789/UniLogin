package io.github.codfish789.unilogin.core.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Wire codec for protocol v1: {@code wire = [discriminator u8 = messageType] || appFrame} where
 * {@code appFrame = "ULGN" || protocolVersion u16be || messageType u8 || fields}. All multi-byte
 * integers are big-endian. This is the single place where byte layout is implemented; every
 * loader adapter (Forge SimpleChannel encoder/decoder, Fabric CustomPayload, 1.7.10 raw payload)
 * feeds/consumes these exact bytes.
 */
public final class WireCodec {
    private WireCodec() {
    }

    /** Classification of wire decoding failures. */
    public enum Kind {
        /** Discriminator is not a registered v1 message type: silently drop, never a violation. */
        UNREGISTERED,
        /** Registered type, valid magic/type, but protocolVersion != 1: degrade to chat (ERR 30). */
        VERSION_MISMATCH,
        /** Malformed frame / invalid fields / direction mismatch: application-level violation. */
        VIOLATION,
        /** Frame exceeds the inbound size limit: reject/drop. */
        TOO_LARGE
    }

    /** Thrown when an inbound frame cannot be accepted; carries only a non-sensitive classification. */
    public static final class WireException extends Exception {
        private final Kind kind;

        public WireException(Kind kind, String message) {
            super(message);
            this.kind = kind;
        }

        public Kind kind() {
            return kind;
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    /** A decoded wire frame: discriminator equals the message type. */
    public static final class Decoded {
        private final int discriminator;
        private final Object message;

        public Decoded(int discriminator, Object message) {
            this.discriminator = discriminator;
            this.message = message;
        }

        public int discriminator() { return discriminator; }
        public Object message() { return message; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Decoded)) return false;
            Decoded d = (Decoded) o;
            return discriminator == d.discriminator && java.util.Objects.equals(message, d.message);
        }

        @Override
        public int hashCode() {
            return 31 * discriminator + (message == null ? 0 : message.hashCode());
        }

        @Override
        public String toString() {
            return "Decoded{discriminator=" + discriminator + ", message=" + message + "}";
        }
    }

    // ------------------------------------------------------------------ encode

    public static int typeOf(Object message) {
        if (message instanceof Messages.Challenge) return ProtocolConstants.S2C_AUTH_CHALLENGE;
        if (message instanceof Messages.ModeState) return ProtocolConstants.S2C_MODE_STATE;
        if (message instanceof Messages.OpenGui) return ProtocolConstants.S2C_OPEN_GUI;
        if (message instanceof Messages.AuthResult) return ProtocolConstants.S2C_AUTH_RESULT;
        if (message instanceof Messages.Kick) return ProtocolConstants.S2C_KICK;
        if (message instanceof Messages.Error) return ProtocolConstants.S2C_ERROR;
        if (message instanceof Messages.ClientHello) return ProtocolConstants.C2S_CLIENT_HELLO;
        if (message instanceof Messages.ModeSwitch) return ProtocolConstants.C2S_MODE_SWITCH;
        if (message instanceof Messages.AuthSubmit) return ProtocolConstants.C2S_AUTH_SUBMIT;
        throw new IllegalArgumentException("unsupported message class: " + (message == null ? "null" : message.getClass().getName()));
    }

    /** Encodes the appFrame (7-byte header + fields), without the transport discriminator. */
    public static byte[] encodeAppFrame(Object message) {
        int type = typeOf(message);
        Writer w = new Writer();
        w.raw(ProtocolConstants.MAGIC);
        w.u16(ProtocolConstants.PROTOCOL_VERSION);
        w.u8(type);
        if (message instanceof Messages.Challenge) {
            Messages.Challenge m = (Messages.Challenge) message;
            require(m.nonce() != null && m.nonce().length == ProtocolConstants.NONCE_LEN, "challenge nonce length");
            require(m.rsaPublicKeyDer() != null && m.rsaPublicKeyDer().length >= ProtocolConstants.RSA_MIN_DER
                    && m.rsaPublicKeyDer().length <= ProtocolConstants.RSA_MAX_DER, "challenge rsa key length");
            require(m.defaultUiMode() == 1 || m.defaultUiMode() == 2, "challenge defaultUiMode");
            require(m.challengeTtlSeconds() >= 1 && m.challengeTtlSeconds() <= 3600, "challenge ttl");
            require(m.authTimeoutSeconds() >= 1 && m.authTimeoutSeconds() <= 3600, "challenge auth timeout");
            require(m.remainingAttempts() >= 0 && m.remainingAttempts() <= 255, "challenge remainingAttempts");
            require(m.minPasswordLength() >= 6 && m.minPasswordLength() <= 128, "challenge min length");
            require(m.maxPasswordLength() >= m.minPasswordLength() && m.maxPasswordLength() <= 128, "challenge max length");
            byte[] regex = utf8(m.whitelistRegex() == null ? "" : m.whitelistRegex());
            require(regex.length >= 1 && regex.length <= ProtocolConstants.MAX_WHITELIST_BYTES, "challenge whitelist length");
            byte[] title = utf8(m.title() == null ? "" : m.title());
            require(title.length <= ProtocolConstants.MAX_TITLE_BYTES, "challenge title length");
            byte[] welcome = utf8(m.welcome() == null ? "" : m.welcome());
            require(welcome.length <= ProtocolConstants.MAX_WELCOME_BYTES, "challenge welcome length");
            w.raw(m.nonce());
            w.u16(m.rsaPublicKeyDer().length);
            w.raw(m.rsaPublicKeyDer());
            w.u8(m.defaultUiMode());
            w.u16(m.challengeTtlSeconds());
            w.u16(m.authTimeoutSeconds());
            w.u8(m.remainingAttempts());
            w.u8(m.minPasswordLength());
            w.u8(m.maxPasswordLength());
            w.u16(regex.length);
            w.raw(regex);
            w.u16(title.length);
            w.raw(title);
            w.u16(welcome.length);
            w.raw(welcome);
        } else if (message instanceof Messages.ModeState) {
            Messages.ModeState m = (Messages.ModeState) message;
            require(m.mode() == 1 || m.mode() == 2, "modeState mode");
            require(m.mode() != 2 || !m.guiOpen(), "modeState chat must not open gui");
            require(m.reason() >= 0 && m.reason() <= 5, "modeState reason");
            require(m.remainingAuthTimeoutSeconds() >= 0 && m.remainingAuthTimeoutSeconds() <= 3600, "modeState remaining");
            w.u8(m.mode());
            w.u8(m.guiOpen() ? 1 : 0);
            w.u8(m.reason());
            w.u16(m.remainingAuthTimeoutSeconds());
        } else if (message instanceof Messages.OpenGui) {
            Messages.OpenGui m = (Messages.OpenGui) message;
            require(m.form() == 1 || m.form() == 2, "openGui form");
            require(m.remainingAuthTimeoutSeconds() >= 1 && m.remainingAuthTimeoutSeconds() <= 3600, "openGui remaining");
            require(m.reason() >= 0 && m.reason() <= 3, "openGui reason");
            w.u8(m.form());
            w.u16(m.remainingAuthTimeoutSeconds());
            w.u8(m.reason());
        } else if (message instanceof Messages.AuthResult) {
            Messages.AuthResult m = (Messages.AuthResult) message;
            require(m.action() >= 0 && m.action() <= 2, "authResult action");
            ResultCode code = ResultCode.fromCode(m.code());
            require(code != null && code.allowedInAuthResult(), "authResult code");
            require(m.remainingAttempts() >= 0 && m.remainingAttempts() <= 255, "authResult remainingAttempts");
            require(m.retryAfterMs() >= 0 && m.retryAfterMs() <= ProtocolConstants.MAX_RETRY_AFTER_MS, "authResult retryAfterMs");
            require(m.banRemainingMs() >= 0, "authResult banRemainingMs");
            require(m.authMethod() >= 0 && m.authMethod() <= 4, "authResult authMethod");
            if (code == ResultCode.OK) {
                require(m.authMethod() >= 1 || (m.authMethod() == 0 && m.action() == 2), "authResult OK method/action");
            } else {
                require(m.authMethod() == 0, "authResult non-OK must have authMethod 0");
            }
            if (code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || code == ResultCode.ERR_IP_TEMP_BANNED) {
                require(m.banRemainingMs() > 0, "authResult ban code requires banRemainingMs > 0");
            } else {
                require(m.banRemainingMs() == 0, "authResult non-ban code requires banRemainingMs == 0");
            }
            w.u8(m.action());
            w.u64(m.requestId());
            w.u16(m.code());
            w.u8(m.remainingAttempts());
            w.u32(m.retryAfterMs());
            w.u64(m.banRemainingMs());
            w.u8(m.authMethod());
        } else if (message instanceof Messages.Kick) {
            Messages.Kick m = (Messages.Kick) message;
            ResultCode code = ResultCode.fromCode(m.reason());
            require(code != null && code.allowedInKick(), "kick reason");
            if (code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || code == ResultCode.ERR_IP_TEMP_BANNED) {
                require(m.banRemainingMs() > 0, "kick ban code requires banRemainingMs > 0");
            } else {
                require(m.banRemainingMs() == 0, "kick non-ban code requires banRemainingMs == 0");
            }
            w.u16(m.reason());
            w.u64(m.banRemainingMs());
        } else if (message instanceof Messages.Error) {
            Messages.Error m = (Messages.Error) message;
            ResultCode code = ResultCode.fromCode(m.code());
            require(code != null && code.allowedInError(), "error code");
            require(m.serverProtocolVersion() >= 0 && m.serverProtocolVersion() <= 0xFFFF, "error serverProtocolVersion");
            require(m.retryAfterMs() >= 0 && m.retryAfterMs() <= ProtocolConstants.MAX_RETRY_AFTER_MS, "error retryAfterMs");
            w.u16(m.code());
            w.u16(m.serverProtocolVersion());
            w.u32(m.retryAfterMs());
        } else if (message instanceof Messages.ClientHello) {
            Messages.ClientHello m = (Messages.ClientHello) message;
            require(isAscii(m.locale(), 2, 32, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-"), "clientHello locale");
            require(m.preferredUiMode() >= 0 && m.preferredUiMode() <= 2, "clientHello preferredUiMode");
            require(isAscii(m.clientModVersion(), 1, 32, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._+-"), "clientHello modVersion");
            w.u8(m.locale().length());
            w.ascii(m.locale());
            w.u8(m.preferredUiMode());
            w.u8(m.clientModVersion().length());
            w.ascii(m.clientModVersion());
        } else if (message instanceof Messages.ModeSwitch) {
            Messages.ModeSwitch m = (Messages.ModeSwitch) message;
            require(m.requestedMode() == 1 || m.requestedMode() == 2, "modeSwitch requestedMode");
            w.u8(m.requestedMode());
        } else if (message instanceof Messages.AuthSubmit) {
            Messages.AuthSubmit m = (Messages.AuthSubmit) message;
            require(m.rsaCiphertext() != null && m.rsaCiphertext().length == ProtocolConstants.RSA_CIPHERTEXT_LEN, "authSubmit rsa length");
            require(m.iv() != null && m.iv().length == ProtocolConstants.IV_LEN, "authSubmit iv length");
            require(m.ciphertext() != null && m.ciphertext().length >= ProtocolConstants.MIN_CT_LEN
                    && m.ciphertext().length <= ProtocolConstants.MAX_CT_LEN, "authSubmit ciphertext length");
            w.u64(m.requestId());
            w.u16(m.rsaCiphertext().length);
            w.raw(m.rsaCiphertext());
            w.raw(m.iv());
            w.u16(m.ciphertext().length);
            w.raw(m.ciphertext());
        } else {
            throw new IllegalArgumentException("unsupported message");
        }
        return w.toByteArray();
    }

    /** Encodes the complete wire payload: 1-byte discriminator || appFrame. */
    public static byte[] encodeWire(Object message) {
        int type = typeOf(message);
        byte[] appFrame = encodeAppFrame(message);
        byte[] wire = new byte[appFrame.length + 1];
        wire[0] = (byte) type;
        System.arraycopy(appFrame, 0, wire, 1, appFrame.length);
        return wire;
    }

    // ------------------------------------------------------------------ decode

    /**
     * Decodes a wire payload (1-byte discriminator + appFrame).
     *
     * @param wire            raw payload bytes
     * @param maxInboundBytes inbound limit (already clamped to the protocol hard limit 4096)
     * @throws WireException classified failure; callers must apply the protocol rules per kind
     */
    public static Decoded decodeWire(byte[] wire, int maxInboundBytes) throws WireException {
        int limit = Math.min(maxInboundBytes, ProtocolConstants.MAX_WIRE_ABS);
        if (wire == null || wire.length == 0) {
            throw new WireException(Kind.VIOLATION, "empty frame");
        }
        if (wire.length > limit) {
            throw new WireException(Kind.TOO_LARGE, "frame exceeds inbound limit");
        }
        int discriminator = wire[0] & 0xFF;
        if (!ProtocolConstants.isRegistered(discriminator)) {
            throw new WireException(Kind.UNREGISTERED, "unregistered discriminator");
        }
        if (wire.length < 1 + ProtocolConstants.HEADER_LEN) {
            throw new WireException(Kind.VIOLATION, "frame shorter than header");
        }
        for (int i = 0; i < 4; i++) {
            if (wire[1 + i] != ProtocolConstants.MAGIC[i]) {
                throw new WireException(Kind.VIOLATION, "bad magic");
            }
        }
        int version = ((wire[5] & 0xFF) << 8) | (wire[6] & 0xFF);
        int type = wire[7] & 0xFF;
        if (type != discriminator) {
            throw new WireException(Kind.VIOLATION, "header type does not match discriminator");
        }
        if (version != ProtocolConstants.PROTOCOL_VERSION) {
            throw new WireException(Kind.VERSION_MISMATCH, "protocol version mismatch: " + version);
        }
        Reader r = new Reader(wire, 8, wire.length - 8);
        Object message = decodeBody(discriminator, r);
        if (r.remaining() != 0) {
            throw new WireException(Kind.VIOLATION, "trailing bytes: " + r.remaining());
        }
        return new Decoded(discriminator, message);
    }

    /** Decodes a bare appFrame (as delivered to Forge/NeoForge SimpleChannel decoders). */
    public static Decoded decodeAppFrame(byte[] appFrame) throws WireException {
        if (appFrame == null || appFrame.length < ProtocolConstants.HEADER_LEN) {
            throw new WireException(Kind.VIOLATION, "appFrame shorter than header");
        }
        byte[] wire = new byte[appFrame.length + 1];
        System.arraycopy(appFrame, 0, wire, 1, appFrame.length);
        wire[0] = appFrame[6];
        return decodeWire(wire, ProtocolConstants.MAX_WIRE_ABS);
    }

    private static Object decodeBody(int type, Reader r) throws WireException {
        try {
            switch (type) {
                case ProtocolConstants.S2C_AUTH_CHALLENGE: {
                    byte[] nonce = r.bytes(ProtocolConstants.NONCE_LEN);
                    int pubLen = r.u16();
                    if (pubLen < ProtocolConstants.RSA_MIN_DER || pubLen > ProtocolConstants.RSA_MAX_DER) {
                        throw violation("rsa key length");
                    }
                    byte[] pub = r.bytes(pubLen);
                    int mode = r.u8();
                    if (mode != 1 && mode != 2) {
                        throw violation("defaultUiMode");
                    }
                    int ttl = r.u16();
                    int authTimeout = r.u16();
                    if (ttl < 1 || ttl > 3600 || authTimeout < 1 || authTimeout > 3600) {
                        throw violation("ttl/timeout out of range");
                    }
                    int remainingAttempts = r.u8();
                    int min = r.u8();
                    int max = r.u8();
                    if (min < 6 || max > 128 || min > max) {
                        throw violation("password length bounds");
                    }
                    int regexLen = r.u16();
                    if (regexLen < 1 || regexLen > ProtocolConstants.MAX_WHITELIST_BYTES) {
                        throw violation("whitelist length");
                    }
                    String regex = r.utf8(regexLen);
                    int titleLen = r.u16();
                    if (titleLen > ProtocolConstants.MAX_TITLE_BYTES) {
                        throw violation("title length");
                    }
                    String title = r.utf8(titleLen);
                    checkText(title, "title");
                    int welcomeLen = r.u16();
                    if (welcomeLen > ProtocolConstants.MAX_WELCOME_BYTES) {
                        throw violation("welcome length");
                    }
                    String welcome = r.utf8(welcomeLen);
                    checkText(welcome, "welcome");
                    return new Messages.Challenge(nonce, pub, mode, ttl, authTimeout, remainingAttempts, min, max, regex, title, welcome);
                }
                case ProtocolConstants.S2C_MODE_STATE: {
                    int mode = r.u8();
                    int guiOpen = r.u8();
                    int reason = r.u8();
                    if (mode != 1 && mode != 2) {
                        throw violation("mode");
                    }
                    if (guiOpen != 0 && guiOpen != 1) {
                        throw violation("guiOpen");
                    }
                    if (mode == 2 && guiOpen == 1) {
                        throw violation("chat mode with guiOpen");
                    }
                    int remaining = r.u16();
                    if (remaining > 3600) {
                        throw violation("remaining");
                    }
                    if (reason > 5) {
                        reason = ProtocolConstants.MODE_REASON_UNSPECIFIED;
                    }
                    return new Messages.ModeState(mode, guiOpen == 1, reason, remaining);
                }
                case ProtocolConstants.S2C_OPEN_GUI: {
                    int form = r.u8();
                    if (form != 1 && form != 2) {
                        throw violation("form");
                    }
                    int remaining = r.u16();
                    if (remaining < 1 || remaining > 3600) {
                        throw violation("remaining");
                    }
                    int reason = r.u8();
                    if (reason > 3) {
                        reason = ProtocolConstants.OPEN_REASON_INITIAL;
                    }
                    return new Messages.OpenGui(form, remaining, reason);
                }
                case ProtocolConstants.S2C_AUTH_RESULT: {
                    int action = r.u8();
                    long requestId = r.u64();
                    int code = r.u16();
                    int remaining = r.u8();
                    int retry = (int) r.u32();
                    long ban = r.u64();
                    int method = r.u8();
                    if (action > 2) {
                        throw violation("action");
                    }
                    if (retry > ProtocolConstants.MAX_RETRY_AFTER_MS) {
                        throw violation("retryAfterMs");
                    }
                    if (method > 4) {
                        throw violation("authMethod");
                    }
                    if (ban < 0) {
                        throw violation("banRemainingMs");
                    }
                    return new Messages.AuthResult(action, requestId, code, remaining, retry, ban, method);
                }
                case ProtocolConstants.S2C_KICK: {
                    int reason = r.u16();
                    long ban = r.u64();
                    if (ban < 0) {
                        throw violation("banRemainingMs");
                    }
                    return new Messages.Kick(reason, ban);
                }
                case ProtocolConstants.S2C_ERROR: {
                    int code = r.u16();
                    int ver = r.u16();
                    int retry = (int) r.u32();
                    if (retry > ProtocolConstants.MAX_RETRY_AFTER_MS) {
                        throw violation("retryAfterMs");
                    }
                    return new Messages.Error(code, ver, retry);
                }
                case ProtocolConstants.C2S_CLIENT_HELLO: {
                    int localeLen = r.u8();
                    if (localeLen < ProtocolConstants.MIN_LOCALE_BYTES || localeLen > ProtocolConstants.MAX_LOCALE_BYTES) {
                        throw violation("locale length");
                    }
                    byte[] locBytes = r.bytes(localeLen);
                    String locale = ascii(locBytes, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-");
                    int preferred = r.u8();
                    if (preferred > 2) {
                        throw violation("preferredUiMode");
                    }
                    int verLen = r.u8();
                    if (verLen < 1 || verLen > ProtocolConstants.MAX_MOD_VERSION_BYTES) {
                        throw violation("mod version length");
                    }
                    byte[] verBytes = r.bytes(verLen);
                    String ver = ascii(verBytes, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._+-");
                    return new Messages.ClientHello(locale, preferred, ver);
                }
                case ProtocolConstants.C2S_MODE_SWITCH: {
                    int requested = r.u8();
                    if (requested != 1 && requested != 2) {
                        throw violation("requestedMode");
                    }
                    return new Messages.ModeSwitch(requested);
                }
                case ProtocolConstants.C2S_AUTH_SUBMIT: {
                    long requestId = r.u64();
                    int rsaLen = r.u16();
                    if (rsaLen != ProtocolConstants.RSA_CIPHERTEXT_LEN) {
                        throw violation("rsaCiphertextLen");
                    }
                    byte[] rsaCt = r.bytes(rsaLen);
                    byte[] iv = r.bytes(ProtocolConstants.IV_LEN);
                    int ctLen = r.u16();
                    if (ctLen < ProtocolConstants.MIN_CT_LEN || ctLen > ProtocolConstants.MAX_CT_LEN) {
                        throw violation("ciphertextLen");
                    }
                    byte[] ct = r.bytes(ctLen);
                    if (r.remaining() != 0) {
                        throw violation("authSubmit trailing bytes");
                    }
                    return new Messages.AuthSubmit(requestId, rsaCt, iv, ct);
                }
                default:
                    throw violation("unregistered type");
            }
        } catch (WireException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new WireException(Kind.VIOLATION, "malformed fields");
        }
    }

    /**
     * Best-effort extraction of the clear requestId from an AuthSubmit wire frame, used to decide
     * between S2C_AUTH_RESULT(18) and S2C_ERROR(18) for malformed AuthSubmit frames.
     *
     * @param wire raw payload
     * @return clear requestId, or {@code null} when the bytes cannot be trusted to contain it
     */
    public static Long tryExtractRequestId(byte[] wire) {
        if (wire == null || wire.length < 1 + 7 + 8) {
            return null;
        }
        if ((wire[0] & 0xFF) != ProtocolConstants.C2S_AUTH_SUBMIT) {
            return null;
        }
        for (int i = 0; i < 4; i++) {
            if (wire[1 + i] != ProtocolConstants.MAGIC[i]) {
                return null;
            }
        }
        if (wire[7] != (byte) ProtocolConstants.C2S_AUTH_SUBMIT) {
            return null;
        }
        long id = 0;
        for (int i = 0; i < 8; i++) {
            id = (id << 8) | (wire[8 + i] & 0xFFL);
        }
        return id;
    }

    private static WireException violation(String reason) {
        return new WireException(Kind.VIOLATION, reason);
    }

    private static void require(boolean condition, String what) {
        if (!condition) {
            throw new IllegalArgumentException("invalid outbound message: " + what);
        }
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static boolean isAscii(String s, int minLen, int maxLen, String allowed) {
        if (s == null || s.length() < minLen || s.length() > maxLen) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (allowed.indexOf(s.charAt(i)) < 0) {
                return false;
            }
        }
        return true;
    }

    private static String ascii(byte[] b, String allowed) throws WireException {
        StringBuilder sb = new StringBuilder(b.length);
        for (byte value : b) {
            int c = value & 0xFF;
            if (c < 0x20 || c > 0x7E || allowed.indexOf(c) < 0) {
                throw violation("invalid ascii field");
            }
            sb.append((char) c);
        }
        return sb.toString();
    }

    private static void checkText(String s, String what) throws WireException {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c < 0x20 && c != '\n') || c == 0x7F) {
                throw violation("illegal control character in " + what);
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream(64);

        void raw(byte[] b) {
            out.write(b, 0, b.length);
        }

        void ascii(String s) {
            for (int i = 0; i < s.length(); i++) {
                out.write(s.charAt(i) & 0xFF);
            }
        }

        void u8(int v) {
            out.write(v & 0xFF);
        }

        void u16(int v) {
            out.write((v >>> 8) & 0xFF);
            out.write(v & 0xFF);
        }

        void u32(long v) {
            out.write((int) ((v >>> 24) & 0xFF));
            out.write((int) ((v >>> 16) & 0xFF));
            out.write((int) ((v >>> 8) & 0xFF));
            out.write((int) (v & 0xFF));
        }

        void u64(long v) {
            for (int shift = 56; shift >= 0; shift -= 8) {
                out.write((int) ((v >>> shift) & 0xFF));
            }
        }

        byte[] toByteArray() {
            return out.toByteArray();
        }
    }

    private static final class Reader {
        private final byte[] data;
        private int pos;
        private final int end;

        Reader(byte[] data, int offset, int length) {
            this.data = data;
            this.pos = offset;
            this.end = offset + length;
        }

        int remaining() {
            return end - pos;
        }

        private void need(int n) throws WireException {
            if (n < 0 || end - pos < n) {
                throw violation("truncated frame");
            }
        }

        int u8() throws WireException {
            need(1);
            return data[pos++] & 0xFF;
        }

        int u16() throws WireException {
            need(2);
            int v = ((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF);
            pos += 2;
            return v;
        }

        long u32() throws WireException {
            need(4);
            long v = ((long) (data[pos] & 0xFF) << 24) | ((long) (data[pos + 1] & 0xFF) << 16)
                    | ((long) (data[pos + 2] & 0xFF) << 8) | (long) (data[pos + 3] & 0xFF);
            pos += 4;
            return v;
        }

        long u64() throws WireException {
            need(8);
            long v = 0;
            for (int i = 0; i < 8; i++) {
                v = (v << 8) | (data[pos + i] & 0xFFL);
            }
            pos += 8;
            return v;
        }

        byte[] bytes(int n) throws WireException {
            need(n);
            byte[] out = new byte[n];
            System.arraycopy(data, pos, out, 0, n);
            pos += n;
            return out;
        }

        String utf8(int n) throws WireException {
            byte[] b = bytes(n);
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            try {
                return decoder.decode(ByteBuffer.wrap(b)).toString();
            } catch (CharacterCodingException e) {
                throw violation("invalid utf8");
            }
        }
    }
}
