package io.github.codfish789.unilogin.protocol;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.interfaces.RSAPublicKey;

/**
 * Binary codec for UniLogin Protocol v1 (PROTOCOL.md sections 1-3, 9).
 *
 * <p>Wire layout: {@code [transportDiscriminator u8 = messageType] || appFrame}; appFrame =
 * {@code "ULGN" || u16 protocolVersion(=1) || u8 messageType || fields}. All multi-byte
 * integers are big-endian. This class is pure Java (no Minecraft types) and is shared by
 * the server, the optional client and the byte-level vector tests.</p>
 */
public final class Frames {

    public static final int PROTOCOL_VERSION = 1;
    public static final int MAGIC = 0x554C474E; // "ULGN"
    public static final int MAX_INBOUND_BYTES = 4096;
    public static final int MAX_VIOLATIONS = 8;
    public static final int HEADER_LENGTH = 7;

    public static final int S2C_AUTH_CHALLENGE = 0x01;
    public static final int S2C_MODE_STATE = 0x02;
    public static final int S2C_OPEN_GUI = 0x03;
    public static final int S2C_AUTH_RESULT = 0x04;
    public static final int S2C_KICK = 0x05;
    public static final int S2C_ERROR = 0x06;
    public static final int C2S_CLIENT_HELLO = 0x11;
    public static final int C2S_MODE_SWITCH = 0x12;
    public static final int C2S_AUTH_SUBMIT = 0x13;

    public static final int UI_GUI = 1;
    public static final int UI_CHAT = 2;
    public static final int FORM_LOGIN = 1;
    public static final int FORM_REGISTER = 2;
    public static final int ACTION_LOGIN = 1;
    public static final int ACTION_REGISTER = 2;
    public static final int AUTH_METHOD_NONE = 0;
    public static final int AUTH_METHOD_PASSWORD = 1;
    public static final int AUTH_METHOD_PREMIUM_AUTO = 2;
    public static final int AUTH_METHOD_IP_SESSION = 3;
    public static final int AUTH_METHOD_FORCE_LOGIN = 4;
    public static final int REASON_UNSPECIFIED = 0;
    public static final int REASON_CLIENT_HELLO = 1;
    public static final int REASON_CLIENT_MODE_SWITCH = 2;
    public static final int REASON_COMMAND = 3;
    public static final int REASON_SERVER_DEFAULT = 4;
    public static final int REASON_REAUTH = 5;
    public static final int REASON_INITIAL = 0;
    public static final int REASON_CLIENT_REQUEST = 2;

    public static final int AUTH_RESULT_LENGTH = 32;
    public static final int MODE_STATE_LENGTH = 12;
    public static final int OPEN_GUI_LENGTH = 11;
    public static final int KICK_LENGTH = 17;
    public static final int ERROR_LENGTH = 15;
    public static final int MODE_SWITCH_LENGTH = 8;
    public static final int AUTH_SUBMIT_FIXED_LENGTH = 287;

    private Frames() {
    }

    // ------------------------------------------------------------------
    // Exceptions
    // ------------------------------------------------------------------

    /**
     * A frame was well-formed enough to identify but violated the protocol. Carries only
     * classification metadata, never frame contents.
     */
    public static final class FrameException extends Exception {
        public final ResultCode code;
        /** Whether this counts toward the server's per-connection application violations. */
        public final boolean countViolation;
        public final boolean versionMismatch;
        public final boolean unknownType;
        /** Registered message type, or -1 when unknown. */
        public final int messageType;
        public final boolean hasRequestId;
        /** Clear requestId read from a malformed AuthSubmit, or 0. */
        public final long requestId;

        FrameException(ResultCode code, boolean countViolation, boolean versionMismatch, boolean unknownType,
                       int messageType, boolean hasRequestId, long requestId, String detail) {
            super(detail == null ? code.name() : detail);
            this.code = code;
            this.countViolation = countViolation;
            this.versionMismatch = versionMismatch;
            this.unknownType = unknownType;
            this.messageType = messageType;
            this.hasRequestId = hasRequestId;
            this.requestId = requestId;
        }
    }

    private static final class Short extends RuntimeException {
        Short() {
            super(null, null, false, false);
        }
    }

    private static FrameException violation(int type, String detail) {
        return new FrameException(ResultCode.ERR_BAD_REQUEST, true, false, false, type, false, 0L, detail);
    }

    private static FrameException violation(long requestId, String detail) {
        return new FrameException(ResultCode.ERR_BAD_REQUEST, true, false, false, C2S_AUTH_SUBMIT,
                true, requestId, detail);
    }

    // ------------------------------------------------------------------
    // Message model
    // ------------------------------------------------------------------

    public interface FrameMessage {
        int type();
    }

    public static final class Challenge implements FrameMessage {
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
            this.nonce = nonce == null ? null : nonce.clone();
            this.rsaPublicKeyDer = rsaPublicKeyDer == null ? null : rsaPublicKeyDer.clone();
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

        @Override
        public int type() {
            return S2C_AUTH_CHALLENGE;
        }
    }

    public static final class ModeState implements FrameMessage {
        public final int mode;
        public final boolean guiOpen;
        public final int reason;
        public final int remainingAuthTimeoutSeconds;

        public ModeState(int mode, boolean guiOpen, int reason, int remainingAuthTimeoutSeconds) {
            this.mode = mode;
            this.guiOpen = guiOpen;
            this.reason = reason;
            this.remainingAuthTimeoutSeconds = remainingAuthTimeoutSeconds;
        }

        @Override
        public int type() {
            return S2C_MODE_STATE;
        }
    }

    public static final class OpenGui implements FrameMessage {
        public final int form;
        public final int remainingAuthTimeoutSeconds;
        public final int reason;

        public OpenGui(int form, int remainingAuthTimeoutSeconds, int reason) {
            this.form = form;
            this.remainingAuthTimeoutSeconds = remainingAuthTimeoutSeconds;
            this.reason = reason;
        }

        @Override
        public int type() {
            return S2C_OPEN_GUI;
        }
    }

    public static final class AuthResult implements FrameMessage {
        public final int action;
        public final long requestId;
        public final ResultCode code;
        public final int remainingAttempts;
        public final int retryAfterMs;
        public final long banRemainingMs;
        public final int authMethod;

        public AuthResult(int action, long requestId, ResultCode code, int remainingAttempts, int retryAfterMs,
                          long banRemainingMs, int authMethod) {
            this.action = action;
            this.requestId = requestId;
            this.code = code;
            this.remainingAttempts = remainingAttempts;
            this.retryAfterMs = retryAfterMs;
            this.banRemainingMs = banRemainingMs;
            this.authMethod = authMethod;
        }

        @Override
        public int type() {
            return S2C_AUTH_RESULT;
        }
    }

    public static final class Kick implements FrameMessage {
        public final ResultCode reason;
        public final long banRemainingMs;

        public Kick(ResultCode reason, long banRemainingMs) {
            this.reason = reason;
            this.banRemainingMs = banRemainingMs;
        }

        @Override
        public int type() {
            return S2C_KICK;
        }
    }

    public static final class ErrorMessage implements FrameMessage {
        public final ResultCode code;
        public final int serverProtocolVersion;
        public final int retryAfterMs;

        public ErrorMessage(ResultCode code, int serverProtocolVersion, int retryAfterMs) {
            this.code = code;
            this.serverProtocolVersion = serverProtocolVersion;
            this.retryAfterMs = retryAfterMs;
        }

        @Override
        public int type() {
            return S2C_ERROR;
        }
    }

    public static final class ClientHello implements FrameMessage {
        public final String locale;
        public final int preferredUiMode;
        public final String clientModVersion;

        public ClientHello(String locale, int preferredUiMode, String clientModVersion) {
            this.locale = locale;
            this.preferredUiMode = preferredUiMode;
            this.clientModVersion = clientModVersion;
        }

        @Override
        public int type() {
            return C2S_CLIENT_HELLO;
        }
    }

    public static final class ModeSwitch implements FrameMessage {
        public final int requestedMode;

        public ModeSwitch(int requestedMode) {
            this.requestedMode = requestedMode;
        }

        @Override
        public int type() {
            return C2S_MODE_SWITCH;
        }
    }

    public static final class AuthSubmit implements FrameMessage {
        public final long requestId;
        public final byte[] rsaCiphertext;
        public final byte[] iv;
        public final byte[] ciphertext;

        public AuthSubmit(long requestId, byte[] rsaCiphertext, byte[] iv, byte[] ciphertext) {
            this.requestId = requestId;
            this.rsaCiphertext = rsaCiphertext == null ? null : rsaCiphertext.clone();
            this.iv = iv == null ? null : iv.clone();
            this.ciphertext = ciphertext == null ? null : ciphertext.clone();
        }

        @Override
        public int type() {
            return C2S_AUTH_SUBMIT;
        }
    }

    /** Plaintext structure inside the AES-GCM ciphertext of AuthSubmit (PROTOCOL.md 3.9). */
    public static final class AuthPlaintext {
        public final byte[] nonce;
        public final long requestId;
        public final int action;
        public final String username;
        public final byte[] password;

        public AuthPlaintext(byte[] nonce, long requestId, int action, String username, byte[] password) {
            this.nonce = nonce;
            this.requestId = requestId;
            this.action = action;
            this.username = username;
            this.password = password;
        }
    }

    // ------------------------------------------------------------------
    // Type registries
    // ------------------------------------------------------------------

    public static boolean isRegisteredType(int type) {
        return (type >= S2C_AUTH_CHALLENGE && type <= S2C_ERROR) || (type >= C2S_CLIENT_HELLO && type <= C2S_AUTH_SUBMIT);
    }

    public static boolean isServerToClient(int type) {
        return type >= S2C_AUTH_CHALLENGE && type <= S2C_ERROR;
    }

    public static boolean isClientToServer(int type) {
        return type >= C2S_CLIENT_HELLO && type <= C2S_AUTH_SUBMIT;
    }

    // ------------------------------------------------------------------
    // Encoding
    // ------------------------------------------------------------------

    public static byte[] encodeAppFrame(FrameMessage message) {
        if (message == null) {
            throw new IllegalArgumentException("message is null");
        }
        int type = message.type();
        if (!isRegisteredType(type)) {
            throw new IllegalArgumentException("unregistered message type " + type);
        }
        Writer w = new Writer();
        w.u32(MAGIC);
        w.u16(PROTOCOL_VERSION);
        w.u8(type);
        if (message instanceof Challenge) {
            encodeChallenge(w, (Challenge) message);
        } else if (message instanceof ModeState) {
            ModeState m = (ModeState) message;
            w.u8(m.mode);
            w.u8(m.guiOpen ? 1 : 0);
            w.u8(m.reason);
            w.u16(m.remainingAuthTimeoutSeconds);
        } else if (message instanceof OpenGui) {
            OpenGui m = (OpenGui) message;
            w.u8(m.form);
            w.u16(m.remainingAuthTimeoutSeconds);
            w.u8(m.reason);
        } else if (message instanceof AuthResult) {
            AuthResult m = (AuthResult) message;
            w.u8(m.action);
            w.u64(m.requestId);
            w.u16(m.code.code());
            w.u8(m.remainingAttempts);
            w.u32(m.retryAfterMs);
            w.u64(m.banRemainingMs);
            w.u8(m.authMethod);
        } else if (message instanceof Kick) {
            Kick m = (Kick) message;
            w.u16(m.reason.code());
            w.u64(m.banRemainingMs);
        } else if (message instanceof ErrorMessage) {
            ErrorMessage m = (ErrorMessage) message;
            w.u16(m.code.code());
            w.u16(m.serverProtocolVersion);
            w.u32(m.retryAfterMs);
        } else if (message instanceof ClientHello) {
            ClientHello m = (ClientHello) message;
            byte[] loc = ascii(m.locale, 2, 32, "locale");
            w.u8(loc.length);
            w.bytes(loc);
            w.u8(m.preferredUiMode);
            byte[] ver = ascii(m.clientModVersion, 1, 32, "clientModVersion");
            w.u8(ver.length);
            w.bytes(ver);
        } else if (message instanceof ModeSwitch) {
            w.u8(((ModeSwitch) message).requestedMode);
        } else if (message instanceof AuthSubmit) {
            AuthSubmit m = (AuthSubmit) message;
            if (m.rsaCiphertext == null || m.rsaCiphertext.length != Crypto.RSA_CIPHERTEXT_BYTES) {
                throw new IllegalArgumentException("RSA ciphertext must be 256 bytes");
            }
            if (m.iv == null || m.iv.length != Crypto.GCM_IV_BYTES) {
                throw new IllegalArgumentException("IV must be 12 bytes");
            }
            if (m.ciphertext == null || m.ciphertext.length < 45 || m.ciphertext.length > 220) {
                throw new IllegalArgumentException("ciphertext length out of range");
            }
            w.u64(m.requestId);
            w.u16(Crypto.RSA_CIPHERTEXT_BYTES);
            w.bytes(m.rsaCiphertext);
            w.bytes(m.iv);
            w.u16(m.ciphertext.length);
            w.bytes(m.ciphertext);
        } else {
            throw new IllegalArgumentException("unsupported message class");
        }
        return w.toByteArray();
    }

    private static void encodeChallenge(Writer w, Challenge m) {
        if (m.nonce == null || m.nonce.length != Crypto.NONCE_BYTES) {
            throw new IllegalArgumentException("nonce must be 16 bytes");
        }
        byte[] der = m.rsaPublicKeyDer;
        if (der == null || der.length < 256 || der.length > 512) {
            throw new IllegalArgumentException("RSA public key DER length out of range");
        }
        byte[] regex = utf8(m.whitelistRegex);
        if (regex.length < 1 || regex.length > 256) {
            throw new IllegalArgumentException("whitelistRegex length out of range");
        }
        byte[] title = utf8(m.title == null ? "" : m.title);
        if (title.length > 128) {
            throw new IllegalArgumentException("title too long");
        }
        byte[] welcome = utf8(m.welcome == null ? "" : m.welcome);
        if (welcome.length > 512) {
            throw new IllegalArgumentException("welcome too long");
        }
        w.bytes(m.nonce);
        w.u16(der.length);
        w.bytes(der);
        w.u8(m.defaultUiMode);
        w.u16(m.challengeTtlSeconds);
        w.u16(m.authTimeoutSeconds);
        w.u8(m.remainingAttempts);
        w.u8(m.minPasswordLength);
        w.u8(m.maxPasswordLength);
        w.u16(regex.length);
        w.bytes(regex);
        w.u16(title.length);
        w.bytes(title);
        w.u16(welcome.length);
        w.bytes(welcome);
    }

    /** Wire bytes = [messageType discriminator] || appFrame. */
    public static byte[] toWire(FrameMessage message) {
        byte[] app = encodeAppFrame(message);
        byte[] wire = new byte[app.length + 1];
        wire[0] = (byte) message.type();
        System.arraycopy(app, 0, wire, 1, app.length);
        return wire;
    }

    public static byte[] encodeAuthPlaintext(AuthPlaintext p) {
        byte[] user = utf8(p.username);
        if (p.nonce == null || p.nonce.length != Crypto.NONCE_BYTES) {
            throw new IllegalArgumentException("nonce must be 16 bytes");
        }
        if (user.length < 1 || user.length > 48) {
            throw new IllegalArgumentException("username length out of range");
        }
        if (p.password == null || p.password.length > 128) {
            throw new IllegalArgumentException("password length out of range");
        }
        Writer w = new Writer();
        w.bytes(p.nonce);
        w.u64(p.requestId);
        w.u8(p.action);
        w.u8(user.length);
        w.bytes(user);
        w.u16(p.password.length);
        w.bytes(p.password);
        return w.toByteArray();
    }

    // ------------------------------------------------------------------
    // Decoding
    // ------------------------------------------------------------------

    /**
     * Decode a received wire frame (discriminator + appFrame).
     *
     * @return the message, or {@code null} for an unregistered discriminator (must be silently
     * dropped, never counted as a violation).
     * @throws FrameException for registered-but-malformed frames, version mismatch, or oversize frames
     */
    public static FrameMessage decodeWire(byte[] wire, int maxInboundBytes) throws FrameException {
        if (wire == null || wire.length == 0) {
            throw violation(-1, null);
        }
        int disc = wire[0] & 0xFF;
        if (!isRegisteredType(disc)) {
            return null;
        }
        int limit = Math.min(MAX_INBOUND_BYTES, Math.max(1, maxInboundBytes));
        if (wire.length > limit) {
            if (disc == C2S_AUTH_SUBMIT && wire.length >= 16
                    && wire[1] == 'U' && wire[2] == 'L' && wire[3] == 'G' && wire[4] == 'N') {
                long rid = readLongAt(wire, 8);
                throw violation(rid, null);
            }
            throw violation(disc, null);
        }
        byte[] app = new byte[wire.length - 1];
        System.arraycopy(wire, 1, app, 0, app.length);
        return decodeAppFrameInternal(app, disc);
    }

    public static FrameMessage decodeWire(byte[] wire) throws FrameException {
        return decodeWire(wire, MAX_INBOUND_BYTES);
    }

    /**
     * Decode an appFrame (7-byte header + fields, no discriminator). Validates
     * {@code appFrame[6] == messageType} and the protocol version.
     */
    public static FrameMessage decodeAppFrame(byte[] appFrame) throws FrameException {
        if (appFrame == null || appFrame.length < HEADER_LENGTH) {
            throw violation(-1, null);
        }
        int type = appFrame[6] & 0xFF;
        if (!isRegisteredType(type)) {
            throw new FrameException(ResultCode.ERR_UNSUPPORTED_MESSAGE, false, false, true, type, false, 0L,
                    "unregistered message type");
        }
        return decodeAppFrameInternal(appFrame, type);
    }

    private static FrameMessage decodeAppFrameInternal(byte[] app, int discriminator) throws FrameException {
        int type = discriminator;
        if (app.length < HEADER_LENGTH) {
            throw violation(type, null);
        }
        if (app[0] != 'U' || app[1] != 'L' || app[2] != 'G' || app[3] != 'N') {
            throw violation(type, null);
        }
        int version = ((app[4] & 0xFF) << 8) | (app[5] & 0xFF);
        int typeByte = app[6] & 0xFF;
        if (typeByte != discriminator) {
            throw violation(type, null);
        }
        if (version != PROTOCOL_VERSION) {
            throw new FrameException(ResultCode.ERR_PROTOCOL_VERSION, false, true, false, type, false, 0L,
                    "protocol version mismatch");
        }
        Reader r = new Reader(app, HEADER_LENGTH);
        try {
            switch (type) {
                case S2C_AUTH_CHALLENGE:
                    return decodeChallenge(r, app.length);
                case S2C_MODE_STATE:
                    return decodeModeState(r, app.length);
                case S2C_OPEN_GUI:
                    return decodeOpenGui(r, app.length);
                case S2C_AUTH_RESULT:
                    return decodeAuthResult(r, app.length);
                case S2C_KICK:
                    return decodeKick(r, app.length);
                case S2C_ERROR:
                    return decodeError(r, app.length);
                case C2S_CLIENT_HELLO:
                    return decodeClientHello(r, app.length);
                case C2S_MODE_SWITCH:
                    return decodeModeSwitch(r, app.length);
                case C2S_AUTH_SUBMIT:
                    return decodeAuthSubmit(r, app.length);
                default:
                    throw new FrameException(ResultCode.ERR_UNSUPPORTED_MESSAGE, false, false, true, type,
                            false, 0L, "unregistered message type");
            }
        } catch (Short s) {
            if (type == C2S_AUTH_SUBMIT) {
                long rid = 0;
                boolean has = false;
                if (app.length >= 16) {
                    rid = readLongAt(app, 8);
                    has = true;
                }
                throw violation(rid, null);
            }
            throw violation(type, null);
        }
    }

    private static Challenge decodeChallenge(Reader r, int total) throws FrameException, Short {
        byte[] nonce = r.bytes(16);
        int pubLen = r.u16();
        if (pubLen < 256 || pubLen > 512) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        byte[] pub = r.bytes(pubLen);
        RSAPublicKey key;
        try {
            key = Crypto.parseRsaPublicKey(pub);
        } catch (GeneralSecurityException e) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        int ui = r.u8();
        if (ui != UI_GUI && ui != UI_CHAT) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        int ttl = r.u16();
        if (ttl < 1 || ttl > 3600) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        int authTimeout = r.u16();
        if (authTimeout < 1 || authTimeout > 3600) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        int remaining = r.u8();
        int minPw = r.u8();
        int maxPw = r.u8();
        if (minPw < 6 || maxPw > 128 || minPw > maxPw) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        int regexLen = r.u16();
        if (regexLen < 1 || regexLen > 256) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        String regex = r.utf8(regexLen);
        if (!io.github.codfish789.unilogin.core.PasswordPolicy.isValidWhitelistRegex(regex)) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        int titleLen = r.u16();
        if (titleLen > 128) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        String title = r.utf8(titleLen);
        if (hasIllegalTextControl(title, true)) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        int welcomeLen = r.u16();
        if (welcomeLen > 512) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        String welcome = r.utf8(welcomeLen);
        if (hasIllegalTextControl(welcome, true)) {
            throw violation(S2C_AUTH_CHALLENGE, null);
        }
        r.requireEnd(total);
        return new Challenge(nonce, pub, ui, ttl, authTimeout, remaining, minPw, maxPw, regex, title, welcome);
    }

    private static ModeState decodeModeState(Reader r, int total) throws FrameException, Short {
        if (total != MODE_STATE_LENGTH) {
            throw violation(S2C_MODE_STATE, null);
        }
        int mode = r.u8();
        int guiOpen = r.u8();
        if ((mode != UI_GUI && mode != UI_CHAT) || (guiOpen != 0 && guiOpen != 1)) {
            throw violation(S2C_MODE_STATE, null);
        }
        if (mode == UI_CHAT && guiOpen != 0) {
            throw violation(S2C_MODE_STATE, null);
        }
        int reason = r.u8();
        int remaining = r.u16();
        if (remaining > 3600) {
            throw violation(S2C_MODE_STATE, null);
        }
        r.requireEnd(total);
        return new ModeState(mode, guiOpen == 1, reason, remaining);
    }

    private static OpenGui decodeOpenGui(Reader r, int total) throws FrameException, Short {
        if (total != OPEN_GUI_LENGTH) {
            throw violation(S2C_OPEN_GUI, null);
        }
        int form = r.u8();
        if (form != FORM_LOGIN && form != FORM_REGISTER) {
            throw violation(S2C_OPEN_GUI, null);
        }
        int remaining = r.u16();
        if (remaining < 1 || remaining > 3600) {
            throw violation(S2C_OPEN_GUI, null);
        }
        int reason = r.u8();
        r.requireEnd(total);
        return new OpenGui(form, remaining, reason);
    }

    private static AuthResult decodeAuthResult(Reader r, int total) throws FrameException, Short {
        if (total != AUTH_RESULT_LENGTH) {
            throw violation(S2C_AUTH_RESULT, null);
        }
        int action = r.u8();
        if (action != 0 && action != ACTION_LOGIN && action != ACTION_REGISTER) {
            throw violation(S2C_AUTH_RESULT, null);
        }
        long requestId = r.u64();
        int codeValue = r.u16();
        ResultCode code = ResultCode.fromCode(codeValue);
        if (code == null || !code.isAuthResultCode()) {
            throw violation(S2C_AUTH_RESULT, null);
        }
        int remaining = r.u8();
        int retry = r.u32();
        if (retry > 5000) {
            throw violation(S2C_AUTH_RESULT, null);
        }
        long banRemaining = r.u64();
        int method = r.u8();
        if (method < 0 || method > 4) {
            throw violation(S2C_AUTH_RESULT, null);
        }
        boolean banCode = code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || code == ResultCode.ERR_IP_TEMP_BANNED;
        if (banCode && banRemaining <= 0) {
            throw violation(S2C_AUTH_RESULT, null);
        }
        if (!banCode && banRemaining != 0) {
            throw violation(S2C_AUTH_RESULT, null);
        }
        if (code == ResultCode.OK) {
            if (method == 0) {
                if (action != ACTION_REGISTER) {
                    throw violation(S2C_AUTH_RESULT, null);
                }
            } else if (remaining != 0xFF) {
                throw violation(S2C_AUTH_RESULT, null);
            }
        } else if (method != 0) {
            throw violation(S2C_AUTH_RESULT, null);
        }
        r.requireEnd(total);
        return new AuthResult(action, requestId, code, remaining, retry, banRemaining, method);
    }

    private static Kick decodeKick(Reader r, int total) throws FrameException, Short {
        if (total != KICK_LENGTH) {
            throw violation(S2C_KICK, null);
        }
        int reasonValue = r.u16();
        ResultCode reason = ResultCode.fromCode(reasonValue);
        if (reason == null || !reason.isKickCode()) {
            throw violation(S2C_KICK, null);
        }
        long banRemaining = r.u64();
        boolean ban = reason == ResultCode.ERR_ACCOUNT_TEMP_BANNED || reason == ResultCode.ERR_IP_TEMP_BANNED;
        if (ban && banRemaining <= 0) {
            throw violation(S2C_KICK, null);
        }
        if (!ban && banRemaining != 0) {
            throw violation(S2C_KICK, null);
        }
        r.requireEnd(total);
        return new Kick(reason, banRemaining);
    }

    private static ErrorMessage decodeError(Reader r, int total) throws FrameException, Short {
        if (total != ERROR_LENGTH) {
            throw violation(S2C_ERROR, null);
        }
        int codeValue = r.u16();
        ResultCode code = ResultCode.fromCode(codeValue);
        if (code == null || !code.isErrorFrameCode()) {
            throw violation(S2C_ERROR, null);
        }
        int serverVersion = r.u16();
        int retry = r.u32();
        if (retry > 5000) {
            throw violation(S2C_ERROR, null);
        }
        r.requireEnd(total);
        return new ErrorMessage(code, serverVersion, retry);
    }

    private static ClientHello decodeClientHello(Reader r, int total) throws FrameException, Short {
        int localeLen = r.u8();
        if (localeLen < 2 || localeLen > 32) {
            throw violation(C2S_CLIENT_HELLO, null);
        }
        byte[] locBytes = r.bytes(localeLen);
        requireAscii(locBytes, "[A-Za-z0-9_-]");
        int preferred = r.u8();
        if (preferred < 0 || preferred > 2) {
            throw violation(C2S_CLIENT_HELLO, null);
        }
        int verLen = r.u8();
        if (verLen < 1 || verLen > 32) {
            throw violation(C2S_CLIENT_HELLO, null);
        }
        byte[] verBytes = r.bytes(verLen);
        requireAscii(verBytes, "[A-Za-z0-9._+-]");
        r.requireEnd(total);
        return new ClientHello(new String(locBytes, StandardCharsets.US_ASCII), preferred,
                new String(verBytes, StandardCharsets.US_ASCII));
    }

    private static ModeSwitch decodeModeSwitch(Reader r, int total) throws FrameException, Short {
        if (total != MODE_SWITCH_LENGTH) {
            throw violation(C2S_MODE_SWITCH, null);
        }
        int requested = r.u8();
        if (requested != UI_GUI && requested != UI_CHAT) {
            throw violation(C2S_MODE_SWITCH, null);
        }
        r.requireEnd(total);
        return new ModeSwitch(requested);
    }

    private static AuthSubmit decodeAuthSubmit(Reader r, int total) throws FrameException, Short {
        long requestId = r.u64();
        int rsaLen = r.u16();
        if (rsaLen != Crypto.RSA_CIPHERTEXT_BYTES) {
            throw violation(requestId, null);
        }
        byte[] rsaCiphertext = r.bytes(rsaLen);
        byte[] iv = r.bytes(Crypto.GCM_IV_BYTES);
        int ctLen = r.u16();
        if (ctLen < 45 || ctLen > 220) {
            throw violation(requestId, null);
        }
        if (total != AUTH_SUBMIT_FIXED_LENGTH + ctLen) {
            throw violation(requestId, null);
        }
        byte[] ciphertext = r.bytes(ctLen);
        r.requireEnd(total);
        return new AuthSubmit(requestId, rsaCiphertext, iv, ciphertext);
    }

    /**
     * Parse and structurally validate the decrypted AuthSubmit plaintext
     * (PROTOCOL.md 3.9/5.5). Returns null when the plaintext is structurally invalid.
     */
    public static AuthPlaintext decodeAuthPlaintext(byte[] plaintext) {
        if (plaintext == null || plaintext.length < 29 || plaintext.length > 204) {
            return null;
        }
        Reader r = new Reader(plaintext, 0);
        try {
            byte[] nonce = r.bytes(16);
            long requestId = r.u64();
            int action = r.u8();
            int userLen = r.u8();
            if (userLen < 1 || userLen > 48) {
                return null;
            }
            String username = r.utf8(userLen);
            int pwLen = r.u16();
            if (pwLen > 128) {
                return null;
            }
            byte[] pw = r.bytes(pwLen);
            r.requireEnd(plaintext.length);
            return new AuthPlaintext(nonce, requestId, action, username, pw);
        } catch (Short s) {
            return null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    static boolean hasIllegalTextControl(String s, boolean allowNewline) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n' && allowNewline) {
                continue;
            }
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    private static void requireAscii(byte[] b, String allowedRegex) {
        for (byte x : b) {
            int c = x & 0xFF;
            if (c < 0x21 || c > 0x7E) {
                throw new IllegalArgumentException("non-printable ASCII");
            }
        }
        String s = new String(b, StandardCharsets.US_ASCII);
        if (!s.matches("^" + allowedRegex + "+$")) {
            throw new IllegalArgumentException("disallowed ASCII");
        }
    }

    private static byte[] ascii(String s, int min, int max, String what) {
        if (s == null) {
            throw new IllegalArgumentException(what + " is null");
        }
        byte[] b = s.getBytes(StandardCharsets.US_ASCII);
        if (b.length < min || b.length > max || !s.equals(new String(b, StandardCharsets.US_ASCII))) {
            throw new IllegalArgumentException(what + " must be ASCII length " + min + ".." + max);
        }
        return b;
    }

    private static byte[] utf8(String s) {
        if (s == null) {
            return new byte[0];
        }
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static long readLongAt(byte[] b, int off) {
        long v = 0;
        for (int i = 0; i < 8; i++) {
            v = (v << 8) | (b[off + i] & 0xFFL);
        }
        return v;
    }

    private static final class Writer {
        private byte[] buf = new byte[64];
        private int len = 0;

        void ensure(int n) {
            if (len + n > buf.length) {
                int cap = Math.max(buf.length * 2, len + n);
                byte[] nb = new byte[cap];
                System.arraycopy(buf, 0, nb, 0, len);
                buf = nb;
            }
        }

        void u8(int v) {
            ensure(1);
            buf[len++] = (byte) v;
        }

        void u16(int v) {
            ensure(2);
            buf[len++] = (byte) (v >>> 8);
            buf[len++] = (byte) v;
        }

        void u32(int v) {
            ensure(4);
            buf[len++] = (byte) (v >>> 24);
            buf[len++] = (byte) (v >>> 16);
            buf[len++] = (byte) (v >>> 8);
            buf[len++] = (byte) v;
        }

        void u64(long v) {
            ensure(8);
            for (int i = 7; i >= 0; i--) {
                buf[len++] = (byte) (v >>> (i * 8));
            }
        }

        void bytes(byte[] b) {
            ensure(b.length);
            System.arraycopy(b, 0, buf, len, b.length);
            len += b.length;
        }

        byte[] toByteArray() {
            byte[] out = new byte[len];
            System.arraycopy(buf, 0, out, 0, len);
            return out;
        }
    }

    private static final class Reader {
        private final byte[] buf;
        private int pos;

        Reader(byte[] buf, int pos) {
            this.buf = buf;
            this.pos = pos;
        }

        int remaining() {
            return buf.length - pos;
        }

        void need(int n) {
            if (n < 0 || remaining() < n) {
                throw new Short();
            }
        }

        int u8() {
            need(1);
            return buf[pos++] & 0xFF;
        }

        int u16() {
            need(2);
            int v = ((buf[pos] & 0xFF) << 8) | (buf[pos + 1] & 0xFF);
            pos += 2;
            return v;
        }

        int u32() {
            need(4);
            int v = ((buf[pos] & 0xFF) << 24) | ((buf[pos + 1] & 0xFF) << 16)
                    | ((buf[pos + 2] & 0xFF) << 8) | (buf[pos + 3] & 0xFF);
            pos += 4;
            return v;
        }

        long u64() {
            need(8);
            long v = 0;
            for (int i = 0; i < 8; i++) {
                v = (v << 8) | (buf[pos++] & 0xFFL);
            }
            return v;
        }

        byte[] bytes(int n) {
            need(n);
            byte[] out = new byte[n];
            System.arraycopy(buf, pos, out, 0, n);
            pos += n;
            return out;
        }

        String utf8(int n) {
            byte[] b = bytes(n);
            CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            try {
                CharBuffer cb = dec.decode(ByteBuffer.wrap(b));
                return cb.toString();
            } catch (CharacterCodingException e) {
                throw new IllegalArgumentException("invalid UTF-8");
            }
        }

        void requireEnd(int expectedTotal) {
            if (pos != expectedTotal || pos != buf.length) {
                throw new Short();
            }
        }
    }
}
