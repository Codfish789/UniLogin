package io.github.codfish789.unilogin.protocol;

import io.github.codfish789.unilogin.crypto.CryptoUtil;

import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Protocol v1 message codecs. All encoders emit a complete {@code appFrame}
 * (7-byte common header + fields); the transport discriminator byte is written by the transport
 * adapter (Forge/NeoForge SimpleChannel index or explicit first byte for Fabric/legacy).
 *
 * <p>Decoders validate the common header, exact length, field bounds, UTF-8 and enum ranges.
 * Failures throw {@link BadFrame}; callers decide between protocol violation counting,
 * downgrade (version mismatch) or ERR_BAD_REQUEST(18).</p>
 */
public final class Messages {
    private Messages() {
    }

    /** Classification of a frame decoding failure. */
    public enum Kind {
        /** Magic/type/length/field invalid within a known protocol version. */
        MALFORMED,
        /** Magic and type readable but protocolVersion is not supported (downgrade, no violation). */
        VERSION_MISMATCH
    }

    /** Controlled frame decoding error. */
    public static final class BadFrame extends Exception {
        private static final long serialVersionUID = 1L;
        public final Kind kind;
        public final boolean hasRequestId;
        public final long requestId;

        public BadFrame(Kind kind, String message) {
            super(message);
            this.kind = kind;
            this.hasRequestId = false;
            this.requestId = 0L;
        }

        public BadFrame(Kind kind, String message, long requestId) {
            super(message);
            this.kind = kind;
            this.hasRequestId = true;
            this.requestId = requestId;
        }

        public static BadFrame malformed(String message) {
            return new BadFrame(Kind.MALFORMED, message);
        }
    }

    /** Common header view. */
    public static final class Header {
        public final int version;
        public final int type;

        public Header(int version, int type) {
            this.version = version;
            this.type = type;
        }
    }

    // ------------------------------------------------------------------ common header

    /**
     * Reads and checks magic/type of an appFrame. Does not enforce version equality; a readable
     * magic with a different version returns that version so callers can downgrade.
     */
    public static Header inspect(byte[] appFrame) throws BadFrame {
        if (appFrame == null || appFrame.length < Protocol.HEADER_LEN) {
            throw BadFrame.malformed("frame shorter than common header");
        }
        if (appFrame[0] != 'U' || appFrame[1] != 'L' || appFrame[2] != 'G' || appFrame[3] != 'N') {
            throw BadFrame.malformed("bad magic");
        }
        int version = ((appFrame[4] & 0xFF) << 8) | (appFrame[5] & 0xFF);
        int type = appFrame[6] & 0xFF;
        if (!Protocol.isRegisteredType(type)) {
            throw BadFrame.malformed("unregistered message type");
        }
        return new Header(version, type);
    }

    public static Header requireHeader(byte[] appFrame, int expectedType) throws BadFrame {
        Header h = inspect(appFrame);
        if (h.version != Protocol.VERSION) {
            throw new BadFrame(Kind.VERSION_MISMATCH, "unsupported protocol version " + h.version);
        }
        if (h.type != expectedType) {
            throw BadFrame.malformed("message type mismatch: header says " + h.type + ", expected " + expectedType);
        }
        return h;
    }

    private static Wire.BadData bad(String why) {
        return new Wire.BadData(why);
    }

    // ------------------------------------------------------------------ challenge

    public static final class Challenge {
        public byte[] nonce;
        public byte[] rsaPublicKeyDer;
        public int defaultUiMode;
        public int challengeTtlSeconds;
        public int authTimeoutSeconds;
        public int remainingAttempts;
        public int minPasswordLength;
        public int maxPasswordLength;
        public String whitelistRegex;
        public String title = "";
        public String welcome = "";

        public static final int MAX_TITLE_BYTES = 128;
        public static final int MAX_WELCOME_BYTES = 512;
        public static final int MAX_REGEX_BYTES = 256;

        public byte[] encode() {
            if (nonce == null || nonce.length != Protocol.NONCE_LEN) {
                throw new IllegalArgumentException("nonce must be 16 bytes");
            }
            if (rsaPublicKeyDer == null || rsaPublicKeyDer.length < 256 || rsaPublicKeyDer.length > 512) {
                throw new IllegalArgumentException("RSA public key DER length out of range");
            }
            CryptoUtil.parseRsaPublicKey(rsaPublicKeyDer);
            if (defaultUiMode != Protocol.MODE_GUI && defaultUiMode != Protocol.MODE_CHAT) {
                throw new IllegalArgumentException("defaultUiMode must be 1 or 2");
            }
            if (challengeTtlSeconds < 1 || challengeTtlSeconds > 3600 || authTimeoutSeconds < 1 || authTimeoutSeconds > 3600) {
                throw new IllegalArgumentException("ttl/timeout seconds out of range");
            }
            if (remainingAttempts < 0 || remainingAttempts > 255) {
                throw new IllegalArgumentException("remainingAttempts out of range");
            }
            if (minPasswordLength < Protocol.MIN_PASSWORD_LENGTH || maxPasswordLength > Protocol.MAX_PASSWORD_LENGTH
                    || minPasswordLength > maxPasswordLength || maxPasswordLength < 1) {
                throw new IllegalArgumentException("password length policy out of range");
            }
            if (whitelistRegex == null) {
                throw new IllegalArgumentException("whitelistRegex missing");
            }
            byte[] regexBytes = whitelistRegex.getBytes(StandardCharsets.UTF_8);
            if (regexBytes.length < 1 || regexBytes.length > MAX_REGEX_BYTES) {
                throw new IllegalArgumentException("whitelistRegex length out of range");
            }
            try {
                Pattern.compile(whitelistRegex);
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException("whitelistRegex does not compile");
            }
            String t = title == null ? "" : title;
            String w = welcome == null ? "" : welcome;
            checkText(t, "title", MAX_TITLE_BYTES, true);
            checkText(w, "welcome", MAX_WELCOME_BYTES, true);
            byte[] titleBytes = t.getBytes(StandardCharsets.UTF_8);
            byte[] welcomeBytes = w.getBytes(StandardCharsets.UTF_8);
            Wire.Writer out = new Wire.Writer(400);
            out.header(Protocol.S2C_AUTH_CHALLENGE);
            out.bytes(nonce);
            out.u16(rsaPublicKeyDer.length).bytes(rsaPublicKeyDer);
            out.u8(defaultUiMode).u16(challengeTtlSeconds).u16(authTimeoutSeconds).u8(remainingAttempts)
                    .u8(minPasswordLength).u8(maxPasswordLength);
            out.u16(regexBytes.length).bytes(regexBytes);
            out.u16(titleBytes.length).bytes(titleBytes);
            out.u16(welcomeBytes.length).bytes(welcomeBytes);
            return out.toByteArray();
        }

        public static Challenge decode(byte[] appFrame) throws BadFrame {
            requireHeader(appFrame, Protocol.S2C_AUTH_CHALLENGE);
            if (appFrame.length > Protocol.HARD_MAX_APPFRAME_BYTES) {
                throw BadFrame.malformed("challenge frame too large");
            }
            try {
                Wire.Reader in = new Wire.Reader(appFrame);
                in.skip(Protocol.HEADER_LEN);
                Challenge c = new Challenge();
                c.nonce = in.bytes(Protocol.NONCE_LEN);
                int keyLen = in.u16();
                if (keyLen < 256 || keyLen > 512) {
                    throw bad("rsaPublicKeyLen out of range");
                }
                c.rsaPublicKeyDer = in.bytes(keyLen);
                try {
                    RSAPublicKey key = CryptoUtil.parseRsaPublicKey(c.rsaPublicKeyDer);
                    if (key.getModulus().bitLength() != 2048) {
                        throw bad("RSA modulus must be 2048 bits");
                    }
                } catch (RuntimeException e) {
                    throw bad("invalid RSA public key");
                }
                c.defaultUiMode = in.u8();
                if (c.defaultUiMode != Protocol.MODE_GUI && c.defaultUiMode != Protocol.MODE_CHAT) {
                    throw bad("defaultUiMode must be 1 or 2");
                }
                c.challengeTtlSeconds = in.u16();
                c.authTimeoutSeconds = in.u16();
                if (c.challengeTtlSeconds < 1 || c.challengeTtlSeconds > 3600
                        || c.authTimeoutSeconds < 1 || c.authTimeoutSeconds > 3600) {
                    throw bad("ttl/timeout seconds out of range");
                }
                c.remainingAttempts = in.u8();
                c.minPasswordLength = in.u8();
                c.maxPasswordLength = in.u8();
                if (c.minPasswordLength < Protocol.MIN_PASSWORD_LENGTH || c.maxPasswordLength > Protocol.MAX_PASSWORD_LENGTH
                        || c.minPasswordLength > c.maxPasswordLength) {
                    throw bad("password length policy out of range");
                }
                int regexLen = in.u16();
                if (regexLen < 1 || regexLen > MAX_REGEX_BYTES) {
                    throw bad("whitelistLen out of range");
                }
                c.whitelistRegex = in.utf8Strict(regexLen);
                try {
                    Pattern.compile(c.whitelistRegex);
                } catch (PatternSyntaxException e) {
                    throw bad("whitelistRegex does not compile");
                }
                int titleLen = in.u16();
                if (titleLen > MAX_TITLE_BYTES) {
                    throw bad("title too long");
                }
                c.title = in.utf8Strict(titleLen);
                checkText(c.title, "title", MAX_TITLE_BYTES, true);
                int welcomeLen = in.u16();
                if (welcomeLen > MAX_WELCOME_BYTES) {
                    throw bad("welcome too long");
                }
                c.welcome = in.utf8Strict(welcomeLen);
                checkText(c.welcome, "welcome", MAX_WELCOME_BYTES, true);
                in.end();
                return c;
            } catch (Wire.BadData e) {
                throw BadFrame.malformed(e.getMessage());
            } catch (IllegalArgumentException e) {
                throw BadFrame.malformed(e.getMessage());
            }
        }
    }

    private static void checkText(String text, String what, int maxBytes, boolean allowNewline) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxBytes) {
            throw new IllegalArgumentException(what + " exceeds " + maxBytes + " bytes");
        }
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\n' && allowNewline) {
                continue;
            }
            if (ch < 0x20 || ch == 0x7F) {
                throw new IllegalArgumentException(what + " contains an illegal control character");
            }
        }
    }

    // ------------------------------------------------------------------ mode state

    public static final class ModeState {
        public int mode;
        public int guiOpen;
        public int reason;
        public int remainingAuthTimeoutSeconds;

        public byte[] encode() {
            if (mode != Protocol.MODE_GUI && mode != Protocol.MODE_CHAT) {
                throw new IllegalArgumentException("mode must be 1 or 2");
            }
            if (guiOpen != 0 && guiOpen != 1) {
                throw new IllegalArgumentException("guiOpen must be 0 or 1");
            }
            if (mode == Protocol.MODE_CHAT && guiOpen != 0) {
                throw new IllegalArgumentException("CHAT mode requires guiOpen=0");
            }
            if (remainingAuthTimeoutSeconds < 0 || remainingAuthTimeoutSeconds > 3600) {
                throw new IllegalArgumentException("remainingAuthTimeoutSeconds out of range");
            }
            return new Wire.Writer(12).header(Protocol.S2C_MODE_STATE).u8(mode).u8(guiOpen).u8(reason & 0xFF)
                    .u16(remainingAuthTimeoutSeconds).toByteArray();
        }

        public static ModeState decode(byte[] appFrame) throws BadFrame {
            requireHeader(appFrame, Protocol.S2C_MODE_STATE);
            if (appFrame.length != 12) {
                throw BadFrame.malformed("mode state frame must be 12 bytes");
            }
            try {
                Wire.Reader in = new Wire.Reader(appFrame);
                in.skip(Protocol.HEADER_LEN);
                ModeState m = new ModeState();
                m.mode = in.u8();
                m.guiOpen = in.u8();
                m.reason = in.u8();
                m.remainingAuthTimeoutSeconds = in.u16();
                in.end();
                if (m.mode != Protocol.MODE_GUI && m.mode != Protocol.MODE_CHAT) {
                    throw BadFrame.malformed("invalid mode");
                }
                if (m.guiOpen != 0 && m.guiOpen != 1) {
                    throw BadFrame.malformed("invalid guiOpen");
                }
                if (m.mode == Protocol.MODE_CHAT && m.guiOpen != 0) {
                    throw BadFrame.malformed("CHAT mode requires guiOpen=0");
                }
                if (m.remainingAuthTimeoutSeconds > 3600) {
                    throw BadFrame.malformed("remaining timeout out of range");
                }
                return m;
            } catch (Wire.BadData e) {
                throw BadFrame.malformed(e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ open gui

    public static final class OpenGui {
        public int form;
        public int remainingAuthTimeoutSeconds;
        public int reason;

        public byte[] encode() {
            if (form != Protocol.FORM_LOGIN && form != Protocol.FORM_REGISTER) {
                throw new IllegalArgumentException("form must be 1 or 2");
            }
            if (remainingAuthTimeoutSeconds < 1 || remainingAuthTimeoutSeconds > 3600) {
                throw new IllegalArgumentException("remainingAuthTimeoutSeconds out of range");
            }
            return new Wire.Writer(11).header(Protocol.S2C_OPEN_GUI).u8(form)
                    .u16(remainingAuthTimeoutSeconds).u8(reason & 0xFF).toByteArray();
        }

        public static OpenGui decode(byte[] appFrame) throws BadFrame {
            requireHeader(appFrame, Protocol.S2C_OPEN_GUI);
            if (appFrame.length != 11) {
                throw BadFrame.malformed("open gui frame must be 11 bytes");
            }
            try {
                Wire.Reader in = new Wire.Reader(appFrame);
                in.skip(Protocol.HEADER_LEN);
                OpenGui g = new OpenGui();
                g.form = in.u8();
                g.remainingAuthTimeoutSeconds = in.u16();
                g.reason = in.u8();
                in.end();
                if (g.form != Protocol.FORM_LOGIN && g.form != Protocol.FORM_REGISTER) {
                    throw BadFrame.malformed("invalid form");
                }
                if (g.remainingAuthTimeoutSeconds < 1 || g.remainingAuthTimeoutSeconds > 3600) {
                    throw BadFrame.malformed("remaining timeout out of range");
                }
                return g;
            } catch (Wire.BadData e) {
                throw BadFrame.malformed(e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ auth result

    public static final class AuthResult {
        public int action;
        public long requestId;
        public int code;
        public int remainingAttempts;
        public long retryAfterMs;
        public long banRemainingMs;
        public int authMethod;

        public byte[] encode() {
            if (action < 0 || action > 2) {
                throw new IllegalArgumentException("action out of range");
            }
            if (!Protocol.isAllowedAuthResultCode(code)) {
                throw new IllegalArgumentException("result code not allowed in AUTH_RESULT: " + code);
            }
            if (remainingAttempts < 0 || remainingAttempts > 255) {
                throw new IllegalArgumentException("remainingAttempts out of range");
            }
            if (retryAfterMs < 0 || retryAfterMs > 5000) {
                throw new IllegalArgumentException("retryAfterMs out of range");
            }
            if (banRemainingMs < 0) {
                throw new IllegalArgumentException("banRemainingMs out of range");
            }
            if (authMethod < 0 || authMethod > 4) {
                throw new IllegalArgumentException("authMethod out of range");
            }
            if (code == Protocol.OK) {
                if (remainingAttempts != 255) {
                    throw new IllegalArgumentException("OK result requires remainingAttempts=0xFF");
                }
                if (banRemainingMs != 0 || retryAfterMs != 0) {
                    throw new IllegalArgumentException("OK result must have zero retry/ban");
                }
                if (requestId == 0L) {
                    if (action != 0 || authMethod < 1 || authMethod > 4) {
                        throw new IllegalArgumentException("proactive OK requires action=0 and authMethod 1..4");
                    }
                } else {
                    if (action != 1 && action != 2) {
                        throw new IllegalArgumentException("OK result requires action LOGIN or REGISTER");
                    }
                    if (authMethod == 0 && action != 2) {
                        throw new IllegalArgumentException("OK with authMethod=0 only allowed for action=REGISTER");
                    }
                }
            } else {
                if (authMethod != 0) {
                    throw new IllegalArgumentException("non-OK result requires authMethod=0");
                }
                boolean banned = code == Protocol.ERR_ACCOUNT_TEMP_BANNED || code == Protocol.ERR_IP_TEMP_BANNED;
                if (banned && banRemainingMs <= 0) {
                    throw new IllegalArgumentException("ban code requires banRemainingMs > 0");
                }
                if (!banned && banRemainingMs != 0) {
                    throw new IllegalArgumentException("banRemainingMs must be 0 for non-ban codes");
                }
            }
            return new Wire.Writer(32).header(Protocol.S2C_AUTH_RESULT).u8(action).u64(requestId).u16(code)
                    .u8(remainingAttempts).u32(retryAfterMs).u64(banRemainingMs).u8(authMethod).toByteArray();
        }

        public static AuthResult decode(byte[] appFrame) throws BadFrame {
            requireHeader(appFrame, Protocol.S2C_AUTH_RESULT);
            if (appFrame.length != 32) {
                throw BadFrame.malformed("auth result frame must be 32 bytes");
            }
            try {
                Wire.Reader in = new Wire.Reader(appFrame);
                in.skip(Protocol.HEADER_LEN);
                AuthResult r = new AuthResult();
                r.action = in.u8();
                r.requestId = in.u64();
                r.code = in.u16();
                r.remainingAttempts = in.u8();
                r.retryAfterMs = in.u32();
                r.banRemainingMs = in.u64();
                r.authMethod = in.u8();
                in.end();
                if (r.action > 2 || !Protocol.isAllowedAuthResultCode(r.code) || r.retryAfterMs > 5000
                        || r.banRemainingMs < 0 || r.authMethod > 4) {
                    throw BadFrame.malformed("auth result field out of range");
                }
                if (r.code == Protocol.OK) {
                    if (r.remainingAttempts != 255) {
                        throw BadFrame.malformed("OK result must carry remainingAttempts=0xFF");
                    }
                    if (r.requestId == 0L && (r.action != 0 || r.authMethod < 1)) {
                        throw BadFrame.malformed("invalid proactive OK");
                    }
                    if (r.requestId != 0L && r.action != 1 && r.action != 2) {
                        throw BadFrame.malformed("invalid OK action");
                    }
                    if (r.authMethod == 0 && r.action != 2) {
                        throw BadFrame.malformed("authMethod=0 only valid for register-only OK");
                    }
                    if (r.banRemainingMs != 0 || r.retryAfterMs != 0) {
                        throw BadFrame.malformed("OK must not carry retry/ban");
                    }
                } else {
                    if (r.authMethod != 0) {
                        throw BadFrame.malformed("non-OK result must carry authMethod=0");
                    }
                    boolean banned = r.code == Protocol.ERR_ACCOUNT_TEMP_BANNED || r.code == Protocol.ERR_IP_TEMP_BANNED;
                    if (banned != (r.banRemainingMs > 0)) {
                        throw BadFrame.malformed("banRemainingMs inconsistent with code");
                    }
                }
                return r;
            } catch (Wire.BadData e) {
                throw BadFrame.malformed(e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ kick / error

    public static final class Kick {
        public int reason;
        public long banRemainingMs;

        public byte[] encode() {
            if (!Protocol.isKickReason(reason)) {
                throw new IllegalArgumentException("reason not allowed in KICK: " + reason);
            }
            boolean banned = reason == Protocol.ERR_ACCOUNT_TEMP_BANNED || reason == Protocol.ERR_IP_TEMP_BANNED;
            if (banned != (banRemainingMs > 0)) {
                throw new IllegalArgumentException("banRemainingMs inconsistent with reason");
            }
            return new Wire.Writer(17).header(Protocol.S2C_KICK).u16(reason).u64(banRemainingMs).toByteArray();
        }

        public static Kick decode(byte[] appFrame) throws BadFrame {
            requireHeader(appFrame, Protocol.S2C_KICK);
            if (appFrame.length != 17) {
                throw BadFrame.malformed("kick frame must be 17 bytes");
            }
            try {
                Wire.Reader in = new Wire.Reader(appFrame);
                in.skip(Protocol.HEADER_LEN);
                Kick k = new Kick();
                k.reason = in.u16();
                k.banRemainingMs = in.u64();
                in.end();
                if (!Protocol.isKickReason(k.reason)) {
                    throw BadFrame.malformed("reason not in KICK subset");
                }
                boolean banned = k.reason == Protocol.ERR_ACCOUNT_TEMP_BANNED || k.reason == Protocol.ERR_IP_TEMP_BANNED;
                if (banned != (k.banRemainingMs > 0)) {
                    throw BadFrame.malformed("banRemainingMs inconsistent with reason");
                }
                return k;
            } catch (Wire.BadData e) {
                throw BadFrame.malformed(e.getMessage());
            }
        }
    }

    public static final class ErrorMessage {
        public int code;
        public int serverProtocolVersion = Protocol.VERSION;
        public long retryAfterMs;

        public byte[] encode() {
            if (!Protocol.isErrorCode(code)) {
                throw new IllegalArgumentException("code not allowed in ERROR: " + code);
            }
            if (serverProtocolVersion < 0 || serverProtocolVersion > 0xFFFF) {
                throw new IllegalArgumentException("serverProtocolVersion out of range");
            }
            if (retryAfterMs < 0 || retryAfterMs > 5000) {
                throw new IllegalArgumentException("retryAfterMs out of range");
            }
            return new Wire.Writer(15).header(Protocol.S2C_ERROR).u16(code).u16(serverProtocolVersion)
                    .u32(retryAfterMs).toByteArray();
        }

        public static ErrorMessage decode(byte[] appFrame) throws BadFrame {
            requireHeader(appFrame, Protocol.S2C_ERROR);
            if (appFrame.length != 15) {
                throw BadFrame.malformed("error frame must be 15 bytes");
            }
            try {
                Wire.Reader in = new Wire.Reader(appFrame);
                in.skip(Protocol.HEADER_LEN);
                ErrorMessage e = new ErrorMessage();
                e.code = in.u16();
                e.serverProtocolVersion = in.u16();
                e.retryAfterMs = in.u32();
                in.end();
                if (!Protocol.isErrorCode(e.code) || e.retryAfterMs > 5000) {
                    throw BadFrame.malformed("error frame field out of range");
                }
                return e;
            } catch (Wire.BadData e) {
                throw BadFrame.malformed(e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ client hello

    public static final class ClientHello {
        public String locale;
        public int preferredUiMode;
        public String clientModVersion;

        public byte[] encode() {
            checkClientHelloFields(locale, preferredUiMode, clientModVersion);
            Wire.Writer out = new Wire.Writer(32).header(Protocol.C2S_CLIENT_HELLO);
            byte[] loc = locale.getBytes(StandardCharsets.US_ASCII);
            byte[] ver = clientModVersion.getBytes(StandardCharsets.US_ASCII);
            out.u8(loc.length).bytes(loc).u8(preferredUiMode).u8(ver.length).bytes(ver);
            return out.toByteArray();
        }

        public static ClientHello decode(byte[] appFrame) throws BadFrame {
            requireHeader(appFrame, Protocol.C2S_CLIENT_HELLO);
            try {
                Wire.Reader in = new Wire.Reader(appFrame);
                in.skip(Protocol.HEADER_LEN);
                ClientHello h = new ClientHello();
                int locLen = in.u8();
                if (locLen < 2 || locLen > 32) {
                    throw BadFrame.malformed("localeLen out of range");
                }
                h.locale = in.asciiStrict(locLen);
                h.preferredUiMode = in.u8();
                int verLen = in.u8();
                if (verLen < 1 || verLen > 32) {
                    throw BadFrame.malformed("clientModVersionLen out of range");
                }
                h.clientModVersion = in.asciiStrict(verLen);
                in.end();
                checkClientHelloFields(h.locale, h.preferredUiMode, h.clientModVersion);
                return h;
            } catch (Wire.BadData e) {
                throw BadFrame.malformed(e.getMessage());
            } catch (IllegalArgumentException e) {
                throw BadFrame.malformed(e.getMessage());
            }
        }
    }

    private static void checkClientHelloFields(String locale, int preferredUiMode, String clientModVersion) {
        if (locale == null || locale.length() < 2 || locale.length() > 32 || !locale.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("locale must be 2..32 chars of [A-Za-z0-9_-]");
        }
        if (preferredUiMode < 0 || preferredUiMode > 2) {
            throw new IllegalArgumentException("preferredUiMode must be 0..2");
        }
        if (clientModVersion == null || clientModVersion.length() < 1 || clientModVersion.length() > 32
                || !clientModVersion.matches("[A-Za-z0-9._+-]+")) {
            throw new IllegalArgumentException("clientModVersion must be 1..32 chars of [A-Za-z0-9._+-]");
        }
    }

    // ------------------------------------------------------------------ mode switch

    public static final class ModeSwitch {
        public int requestedMode;

        public byte[] encode() {
            if (requestedMode != Protocol.MODE_GUI && requestedMode != Protocol.MODE_CHAT) {
                throw new IllegalArgumentException("requestedMode must be 1 or 2");
            }
            return new Wire.Writer(8).header(Protocol.C2S_MODE_SWITCH).u8(requestedMode).toByteArray();
        }

        public static ModeSwitch decode(byte[] appFrame) throws BadFrame {
            requireHeader(appFrame, Protocol.C2S_MODE_SWITCH);
            if (appFrame.length != 8) {
                throw BadFrame.malformed("mode switch frame must be 8 bytes");
            }
            ModeSwitch m = new ModeSwitch();
            m.requestedMode = appFrame[7] & 0xFF;
            if (m.requestedMode != Protocol.MODE_GUI && m.requestedMode != Protocol.MODE_CHAT) {
                throw BadFrame.malformed("requestedMode must be 1 or 2");
            }
            return m;
        }
    }

    // ------------------------------------------------------------------ auth submit

    public static final class AuthSubmit {
        public long requestId;
        public byte[] rsaCiphertext = new byte[0];
        public byte[] iv = new byte[0];
        public byte[] ciphertext = new byte[0];

        public byte[] encode() {
            if (rsaCiphertext == null || rsaCiphertext.length != Protocol.RSA_CIPHERTEXT_LEN) {
                throw new IllegalArgumentException("RSA ciphertext must be exactly 256 bytes");
            }
            if (iv == null || iv.length != Protocol.GCM_IV_LEN) {
                throw new IllegalArgumentException("IV must be exactly 12 bytes");
            }
            if (ciphertext == null || ciphertext.length < Protocol.MIN_CIPHERTEXT_LEN
                    || ciphertext.length > Protocol.MAX_CIPHERTEXT_LEN) {
                throw new IllegalArgumentException("ciphertext length out of range");
            }
            Wire.Writer out = new Wire.Writer(287 + ciphertext.length);
            out.header(Protocol.C2S_AUTH_SUBMIT);
            out.u64(requestId);
            out.u16(Protocol.RSA_CIPHERTEXT_LEN).bytes(rsaCiphertext);
            out.bytes(iv);
            out.u16(ciphertext.length).bytes(ciphertext);
            return out.toByteArray();
        }

        public static AuthSubmit decode(byte[] appFrame) throws BadFrame {
            try {
                requireHeader(appFrame, Protocol.C2S_AUTH_SUBMIT);
            } catch (BadFrame f) {
                throw f;
            }
            if (appFrame.length < 17) {
                throw BadFrame.malformed("auth submit too short for requestId");
            }
            Wire.Reader in = new Wire.Reader(appFrame);
            in.skip(Protocol.HEADER_LEN);
            long clearRequestId = in.u64();
            try {
                int rsaLen = in.u16();
                if (rsaLen != Protocol.RSA_CIPHERTEXT_LEN) {
                    throw new BadFrame(Kind.MALFORMED, "rsaCiphertextLen must be 256", clearRequestId);
                }
                AuthSubmit s = new AuthSubmit();
                s.requestId = clearRequestId;
                s.rsaCiphertext = in.bytes(Protocol.RSA_CIPHERTEXT_LEN);
                s.iv = in.bytes(Protocol.GCM_IV_LEN);
                int ctLen = in.u16();
                if (ctLen < Protocol.MIN_CIPHERTEXT_LEN || ctLen > Protocol.MAX_CIPHERTEXT_LEN) {
                    throw new BadFrame(Kind.MALFORMED, "ciphertextLen out of range", clearRequestId);
                }
                if (appFrame.length != 287 + ctLen) {
                    throw new BadFrame(Kind.MALFORMED, "auth submit frame length mismatch", clearRequestId);
                }
                s.ciphertext = in.bytes(ctLen);
                in.end();
                return s;
            } catch (Wire.BadData e) {
                throw new BadFrame(Kind.MALFORMED, e.getMessage(), clearRequestId);
            }
        }
    }

    // ------------------------------------------------------------------ auth plaintext

    public static final class AuthPlaintext {
        public byte[] nonce;
        public long requestId;
        public int action;
        public String username;
        public String password;
        public byte[] usernameBytes;
        public byte[] passwordBytes;

        public byte[] encode() {
            byte[] userBytes = username == null ? new byte[0] : username.getBytes(StandardCharsets.UTF_8);
            byte[] passBytes = password == null ? new byte[0] : password.getBytes(StandardCharsets.UTF_8);
            long req = requestId;
            byte[] n = nonce;
            int act = action;
            return encodeRaw(n, req, act, userBytes, passBytes);
        }

        public static byte[] encodeRaw(byte[] nonce, long requestId, int action, byte[] usernameBytes, byte[] passwordBytes) {
            if (nonce == null || nonce.length != Protocol.NONCE_LEN) {
                throw new IllegalArgumentException("nonce must be 16 bytes");
            }
            if (action < 0 || action > 255) {
                throw new IllegalArgumentException("action out of range");
            }
            if (usernameBytes == null || usernameBytes.length < 1 || usernameBytes.length > Protocol.MAX_USERNAME_BYTES) {
                throw new IllegalArgumentException("username length must be 1..48 bytes");
            }
            if (passwordBytes == null || passwordBytes.length > Protocol.MAX_PASSWORD_BYTES) {
                throw new IllegalArgumentException("password length must be 0..128 bytes");
            }
            Wire.Writer out = new Wire.Writer(29 + usernameBytes.length + passwordBytes.length);
            out.bytes(nonce).u64(requestId).u8(action);
            out.u8(usernameBytes.length).bytes(usernameBytes);
            out.u16(passwordBytes.length).bytes(passwordBytes);
            return out.toByteArray();
        }

        public static AuthPlaintext decode(byte[] plaintext) throws BadFrame {
            if (plaintext == null || plaintext.length < 29 || plaintext.length > 204) {
                throw BadFrame.malformed("plaintext length out of range");
            }
            try {
                Wire.Reader in = new Wire.Reader(plaintext);
                AuthPlaintext p = new AuthPlaintext();
                p.nonce = in.bytes(Protocol.NONCE_LEN);
                p.requestId = in.u64();
                p.action = in.u8();
                int userLen = in.u8();
                if (userLen < 1 || userLen > Protocol.MAX_USERNAME_BYTES) {
                    throw BadFrame.malformed("usernameLen out of range");
                }
                p.usernameBytes = in.bytes(userLen);
                p.username = strictUtf8(p.usernameBytes);
                int passLen = in.u16();
                if (passLen < 0 || passLen > Protocol.MAX_PASSWORD_BYTES) {
                    throw BadFrame.malformed("passwordLen out of range");
                }
                p.passwordBytes = in.bytes(passLen);
                p.password = strictUtf8(p.passwordBytes);
                in.end();
                return p;
            } catch (Wire.BadData e) {
                throw BadFrame.malformed(e.getMessage());
            }
        }
    }

    /** Strict UTF-8 decoding used for plaintext fields; throws BadFrame on malformed bytes. */
    public static String strictUtf8(byte[] bytes) throws BadFrame {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            throw BadFrame.malformed("invalid UTF-8 in plaintext");
        }
    }
}
