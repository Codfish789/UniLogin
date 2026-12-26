package io.github.codfish789.unilogin.core.protocol;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import io.github.codfish789.unilogin.core.crypto.Crypto;
import io.github.codfish789.unilogin.core.util.StrictUtf8;

/**
 * Encoder/decoder for every Protocol v1 message (appFrame level; the 1-byte transport
 * discriminator is prepended/stripped by the loader adapter).
 */
public final class ProtocolCodec {
    public enum HeaderStatus {
        OK, MALFORMED, VERSION_MISMATCH
    }

    private static final int[] KICK_REASONS = {23, 24, 25, 26, 27, 28, 29, 31, 32, 33, 36, 37};
    private static final int[] ERROR_CODES = {13, 18, 20, 28, 29, 30, 33, 34, 35};

    private ProtocolCodec() {
    }

    // ------------------------------------------------------------------ header

    /**
     * Validates the 7-byte common header against an expected message type.
     * Version mismatch is recognised before the type check so a future protocol can be downgraded.
     */
    public static HeaderStatus checkHeader(byte[] frame, int expectedType) {
        if (frame == null || frame.length < Protocol.HEADER_LENGTH) {
            return HeaderStatus.MALFORMED;
        }
        if (frame[0] != Protocol.MAGIC[0] || frame[1] != Protocol.MAGIC[1]
                || frame[2] != Protocol.MAGIC[2] || frame[3] != Protocol.MAGIC[3]) {
            return HeaderStatus.MALFORMED;
        }
        int version = ((frame[4] & 0xFF) << 8) | (frame[5] & 0xFF);
        if (version != Protocol.VERSION) {
            return HeaderStatus.VERSION_MISMATCH;
        }
        if ((frame[6] & 0xFF) != expectedType) {
            return HeaderStatus.MALFORMED;
        }
        return HeaderStatus.OK;
    }

    /**
     * Reads the clear requestId at appFrame offset 7 when the frame is long enough and starts with
     * the ULGN magic; otherwise {@code null}. Used for best-effort AR(18) error replies.
     */
    public static Long readClearRequestId(byte[] frame) {
        if (frame == null || frame.length < 15) {
            return null;
        }
        if (frame[0] != Protocol.MAGIC[0] || frame[1] != Protocol.MAGIC[1]
                || frame[2] != Protocol.MAGIC[2] || frame[3] != Protocol.MAGIC[3]) {
            return null;
        }
        return readU64(frame, 7);
    }

    // ------------------------------------------------------------------ writes

    private static final class W {
        private byte[] buf = new byte[64];
        private int len;

        void u8(int v) {
            ensure(1);
            buf[len++] = (byte) v;
        }

        void u16(int v) {
            ensure(2);
            buf[len++] = (byte) (v >>> 8);
            buf[len++] = (byte) v;
        }

        void u32(long v) {
            ensure(4);
            buf[len++] = (byte) (v >>> 24);
            buf[len++] = (byte) (v >>> 16);
            buf[len++] = (byte) (v >>> 8);
            buf[len++] = (byte) v;
        }

        void u64(long v) {
            ensure(8);
            for (int i = 0; i < 8; i++) {
                buf[len++] = (byte) (v >>> (56 - 8 * i));
            }
        }

        void raw(byte[] data) {
            ensure(data.length);
            System.arraycopy(data, 0, buf, len, data.length);
            len += data.length;
        }

        private void ensure(int extra) {
            if (len + extra > buf.length) {
                byte[] next = new byte[Math.max(buf.length * 2, len + extra)];
                System.arraycopy(buf, 0, next, 0, len);
                buf = next;
            }
        }

        byte[] done() {
            byte[] out = new byte[len];
            System.arraycopy(buf, 0, out, 0, len);
            return out;
        }
    }

    private static final class R {
        private final byte[] data;
        private int pos;
        private final int end;

        R(byte[] data, int start) {
            this.data = data;
            this.pos = start;
            this.end = data.length;
        }

        int remaining() {
            return end - pos;
        }

        void need(int n) throws ProtocolFormatException {
            if (n < 0 || remaining() < n) {
                throw malformed("truncated field");
            }
        }

        int u8() throws ProtocolFormatException {
            need(1);
            return data[pos++] & 0xFF;
        }

        int u16() throws ProtocolFormatException {
            need(2);
            int v = ((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF);
            pos += 2;
            return v;
        }

        long u32() throws ProtocolFormatException {
            need(4);
            long v = ((long) (data[pos] & 0xFF) << 24) | ((long) (data[pos + 1] & 0xFF) << 16)
                    | ((long) (data[pos + 2] & 0xFF) << 8) | (long) (data[pos + 3] & 0xFF);
            pos += 4;
            return v;
        }

        long u64() throws ProtocolFormatException {
            need(8);
            long v = 0;
            for (int i = 0; i < 8; i++) {
                v = (v << 8) | (data[pos++] & 0xFFL);
            }
            return v;
        }

        byte[] bytes(int n) throws ProtocolFormatException {
            need(n);
            byte[] out = new byte[n];
            System.arraycopy(data, pos, out, 0, n);
            pos += n;
            return out;
        }

        byte[] rest() {
            byte[] out = new byte[remaining()];
            System.arraycopy(data, pos, out, 0, out.length);
            pos = end;
            return out;
        }

        void expectEnd() throws ProtocolFormatException {
            if (remaining() != 0) {
                throw malformed("trailing bytes");
            }
        }
    }

    private static ProtocolFormatException malformed(String message) {
        return new ProtocolFormatException(ProtocolFormatException.Kind.MALFORMED, message);
    }

    private static W header(int type) {
        W w = new W();
        w.raw(Protocol.MAGIC);
        w.u16(Protocol.VERSION);
        w.u8(type);
        return w;
    }

    private static int u16be(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    private static long readU64(byte[] b, int off) {
        long v = 0;
        for (int i = 0; i < 8; i++) {
            v = (v << 8) | (b[off + i] & 0xFFL);
        }
        return v;
    }

    // ------------------------------------------------------------------ S2C encoders

    public static byte[] challenge(byte[] nonce, byte[] rsaPublicKeyDer, int defaultUiMode, int challengeTtlSeconds,
                                   int authTimeoutSeconds, int remainingAttempts, int minPasswordLength,
                                   int maxPasswordLength, String whitelistRegex, String title, String welcome) {
        if (nonce == null || nonce.length != 16) {
            throw new IllegalArgumentException("nonce must be 16 bytes");
        }
        if (rsaPublicKeyDer == null || rsaPublicKeyDer.length < 256 || rsaPublicKeyDer.length > 512) {
            throw new IllegalArgumentException("invalid RSA public key length");
        }
        if (defaultUiMode != Protocol.UI_MODE_GUI && defaultUiMode != Protocol.UI_MODE_CHAT) {
            throw new IllegalArgumentException("invalid defaultUiMode");
        }
        byte[] regex = whitelistRegex.getBytes(StandardCharsets.UTF_8);
        byte[] titleBytes = title == null ? new byte[0] : title.getBytes(StandardCharsets.UTF_8);
        byte[] welcomeBytes = welcome == null ? new byte[0] : welcome.getBytes(StandardCharsets.UTF_8);
        if (regex.length < 1 || regex.length > 256 || titleBytes.length > 128 || welcomeBytes.length > 512) {
            throw new IllegalArgumentException("challenge text field exceeds limit");
        }
        W w = header(Protocol.S2C_AUTH_CHALLENGE);
        w.raw(nonce);
        w.u16(rsaPublicKeyDer.length);
        w.raw(rsaPublicKeyDer);
        w.u8(defaultUiMode);
        w.u16(challengeTtlSeconds);
        w.u16(authTimeoutSeconds);
        w.u8(remainingAttempts);
        w.u8(minPasswordLength);
        w.u8(maxPasswordLength);
        w.u16(regex.length);
        w.raw(regex);
        w.u16(titleBytes.length);
        w.raw(titleBytes);
        w.u16(welcomeBytes.length);
        w.raw(welcomeBytes);
        byte[] out = w.done();
        if (out.length > Protocol.CHALLENGE_MAX_LENGTH) {
            throw new IllegalArgumentException("challenge too long");
        }
        return out;
    }

    public static byte[] modeState(int mode, int guiOpen, int reason, int remainingAuthTimeoutSeconds) {
        W w = header(Protocol.S2C_MODE_STATE);
        w.u8(mode);
        w.u8(guiOpen);
        w.u8(reason);
        w.u16(remainingAuthTimeoutSeconds);
        return w.done();
    }

    public static byte[] openGui(int form, int remainingAuthTimeoutSeconds, int reason) {
        W w = header(Protocol.S2C_OPEN_GUI);
        w.u8(form);
        w.u16(remainingAuthTimeoutSeconds);
        w.u8(reason);
        return w.done();
    }

    public static byte[] authResult(int action, long requestId, int code, int remainingAttempts,
                                    long retryAfterMs, long banRemainingMs, int authMethod) {
        W w = header(Protocol.S2C_AUTH_RESULT);
        w.u8(action);
        w.u64(requestId);
        w.u16(code);
        w.u8(remainingAttempts);
        w.u32(retryAfterMs);
        w.u64(banRemainingMs);
        w.u8(authMethod);
        return w.done();
    }

    public static byte[] kick(int reason, long banRemainingMs) {
        W w = header(Protocol.S2C_KICK);
        w.u16(reason);
        w.u64(banRemainingMs);
        return w.done();
    }

    public static byte[] error(int code, int serverProtocolVersion, long retryAfterMs) {
        W w = header(Protocol.S2C_ERROR);
        w.u16(code);
        w.u16(serverProtocolVersion);
        w.u32(retryAfterMs);
        return w.done();
    }

    // ------------------------------------------------------------------ C2S encoders

    public static byte[] clientHello(String locale, int preferredUiMode, String clientModVersion) {
        byte[] loc = locale.getBytes(StandardCharsets.US_ASCII);
        byte[] ver = clientModVersion.getBytes(StandardCharsets.US_ASCII);
        if (loc.length < 2 || loc.length > 32 || ver.length < 1 || ver.length > 32) {
            throw new IllegalArgumentException("client hello field length");
        }
        W w = header(Protocol.C2S_CLIENT_HELLO);
        w.u8(loc.length);
        w.raw(loc);
        w.u8(preferredUiMode);
        w.u8(ver.length);
        w.raw(ver);
        return w.done();
    }

    public static byte[] modeSwitch(int requestedMode) {
        W w = header(Protocol.C2S_MODE_SWITCH);
        w.u8(requestedMode);
        return w.done();
    }

    public static byte[] authSubmit(long requestId, byte[] rsaCiphertext, byte[] iv, byte[] ciphertext) {
        if (rsaCiphertext == null || rsaCiphertext.length != Protocol.RSA_CIPHERTEXT_LENGTH) {
            throw new IllegalArgumentException("RSA ciphertext must be 256 bytes");
        }
        if (iv == null || iv.length != Protocol.IV_LENGTH) {
            throw new IllegalArgumentException("IV must be 12 bytes");
        }
        if (ciphertext == null || ciphertext.length < Protocol.CIPHERTEXT_MIN
                || ciphertext.length > Protocol.CIPHERTEXT_MAX) {
            throw new IllegalArgumentException("ciphertext length out of range");
        }
        W w = header(Protocol.C2S_AUTH_SUBMIT);
        w.u64(requestId);
        w.u16(Protocol.RSA_CIPHERTEXT_LENGTH);
        w.raw(rsaCiphertext);
        w.raw(iv);
        w.u16(ciphertext.length);
        w.raw(ciphertext);
        return w.done();
    }

    // ------------------------------------------------------------------ S2C parsers

    public static Messages.Challenge parseChallenge(byte[] frame) throws ProtocolFormatException {
        requireHeader(frame, Protocol.S2C_AUTH_CHALLENGE);
        R r = new R(frame, Protocol.HEADER_LENGTH);
        byte[] nonce = r.bytes(16);
        int pubLen = r.u16();
        if (pubLen < 256 || pubLen > 512) {
            throw malformed("rsaPublicKeyLen out of range");
        }
        byte[] pub = r.bytes(pubLen);
        try {
            Crypto.parseRsaPublicKeySpki(pub);
        } catch (Crypto.CryptoException e) {
            throw malformed("invalid RSA public key");
        }
        int defaultUiMode = r.u8();
        if (defaultUiMode != Protocol.UI_MODE_GUI && defaultUiMode != Protocol.UI_MODE_CHAT) {
            throw malformed("invalid defaultUiMode");
        }
        int ttl = r.u16();
        int timeout = r.u16();
        if (ttl < 1 || timeout < 1) {
            throw malformed("non-positive challenge timeout");
        }
        int attempts = r.u8();
        int min = r.u8();
        int max = r.u8();
        if (min < 6 || max > 128 || min > max) {
            throw malformed("invalid password length bounds");
        }
        int regexLen = r.u16();
        if (regexLen < 1 || regexLen > 256) {
            throw malformed("whitelistRegex length out of range");
        }
        String regex = decodeUtf8(r.bytes(regexLen));
        try {
            Pattern.compile(regex);
        } catch (PatternSyntaxException e) {
            throw malformed("invalid whitelist regex");
        }
        String title = readText(r, 128);
        String welcome = readText(r, 512);
        r.expectEnd();
        return new Messages.Challenge(nonce, pub, defaultUiMode, ttl, timeout, attempts, min, max, regex, title, welcome);
    }

    private static String readText(R r, int maxBytes) throws ProtocolFormatException {
        int len = r.u16();
        if (len > maxBytes) {
            throw malformed("text field too long");
        }
        String text = decodeUtf8(r.bytes(len));
        if (StrictUtf8.hasIllegalControl(text, true)) {
            throw malformed("illegal control character in text");
        }
        return text;
    }

    private static String decodeUtf8(byte[] bytes) throws ProtocolFormatException {
        String text = StrictUtf8.decode(bytes);
        if (text == null) {
            throw malformed("invalid UTF-8");
        }
        return text;
    }

    public static Messages.ModeState parseModeState(byte[] frame) throws ProtocolFormatException {
        requireHeader(frame, Protocol.S2C_MODE_STATE);
        if (frame.length != 12) {
            throw malformed("mode state length");
        }
        R r = new R(frame, 7);
        int mode = r.u8();
        int guiOpen = r.u8();
        int reason = r.u8();
        int remaining = r.u16();
        if (mode != Protocol.UI_MODE_GUI && mode != Protocol.UI_MODE_CHAT) {
            throw malformed("invalid mode");
        }
        if (guiOpen != 0 && guiOpen != 1) {
            throw malformed("invalid guiOpen");
        }
        if (mode == Protocol.UI_MODE_CHAT && guiOpen != 0) {
            throw malformed("chat mode with guiOpen=1");
        }
        if (remaining > 3600) {
            throw malformed("remaining timeout out of range");
        }
        return new Messages.ModeState(mode, guiOpen, reason, remaining);
    }

    public static Messages.OpenGui parseOpenGui(byte[] frame) throws ProtocolFormatException {
        requireHeader(frame, Protocol.S2C_OPEN_GUI);
        if (frame.length != 11) {
            throw malformed("open gui length");
        }
        R r = new R(frame, 7);
        int form = r.u8();
        int remaining = r.u16();
        int reason = r.u8();
        if (form != Protocol.FORM_LOGIN && form != Protocol.FORM_REGISTER) {
            throw malformed("invalid form");
        }
        if (remaining < 1 || remaining > 3600) {
            throw malformed("invalid remaining timeout");
        }
        return new Messages.OpenGui(form, remaining, reason);
    }

    public static Messages.AuthResult parseAuthResult(byte[] frame) throws ProtocolFormatException {
        requireHeader(frame, Protocol.S2C_AUTH_RESULT);
        if (frame.length != 32) {
            throw malformed("auth result length");
        }
        R r = new R(frame, 7);
        int action = r.u8();
        long requestId = r.u64();
        int code = r.u16();
        int remaining = r.u8();
        long retry = r.u32();
        long ban = r.u64();
        int method = r.u8();
        if (action > 2) {
            throw malformed("invalid action echo");
        }
        if (!ResultCode.isAuthResultAllowed(code)) {
            throw malformed("code not allowed in auth result");
        }
        if (retry > 5000) {
            throw malformed("retryAfterMs out of range");
        }
        if (method > 4) {
            throw malformed("invalid authMethod");
        }
        if (code == ResultCode.OK) {
            if (method == 0) {
                if (action != Protocol.ACTION_REGISTER) {
                    throw malformed("OK with authMethod=0 requires action=REGISTER");
                }
            } else if (action == 0) {
                // 2026-12-26 P1: the server's PROACTIVE OK notification (chat `/register`,
                // `/login`, `/l`, auto-login/premium and admin forcelogin) is defined by the
                // contract as requestId==0 && action==0 && code==OK && authMethod in 1..4.
                // Rejecting action==0 here made ClientState drop the frame (parse threw) and
                // stay CHAT_MODE/locked after a successful chat command. Only that exact
                // proactive shape is allowed; action==0 with a non-zero requestId stays invalid.
                if (requestId != 0) {
                    throw malformed("OK action=0 with authMethod requires requestId=0");
                }
            } else if (action != Protocol.ACTION_LOGIN && action != Protocol.ACTION_REGISTER) {
                throw malformed("OK with authMethod requires login/register action");
            }
            if (remaining != 0xFF) {
                throw malformed("OK remainingAttempts must be 0xFF");
            }
        } else if (method != 0) {
            throw malformed("non-OK authMethod must be 0");
        }
        if (code == ResultCode.ERR_ALREADY_AUTHENTICATED && remaining != 0xFF) {
            throw malformed("ALREADY_AUTHENTICATED remainingAttempts must be 0xFF");
        }
        boolean banCode = code == ResultCode.ERR_ACCOUNT_TEMP_BANNED || code == ResultCode.ERR_IP_TEMP_BANNED;
        if (banCode ? ban <= 0 : ban != 0) {
            throw malformed("invalid banRemainingMs");
        }
        return new Messages.AuthResult(action, requestId, code, remaining, retry, ban, method);
    }

    public static Messages.Kick parseKick(byte[] frame) throws ProtocolFormatException {
        requireHeader(frame, Protocol.S2C_KICK);
        if (frame.length != 17) {
            throw malformed("kick length");
        }
        R r = new R(frame, 7);
        int reason = r.u16();
        long ban = r.u64();
        if (!contains(KICK_REASONS, reason)) {
            throw malformed("kick reason not in subset");
        }
        boolean banCode = reason == 23 || reason == 24;
        if (banCode ? ban <= 0 : ban != 0) {
            throw malformed("invalid kick banRemainingMs");
        }
        return new Messages.Kick(reason, ban);
    }

    public static Messages.Error parseError(byte[] frame) throws ProtocolFormatException {
        requireHeader(frame, Protocol.S2C_ERROR);
        if (frame.length != 15) {
            throw malformed("error length");
        }
        R r = new R(frame, 7);
        int code = r.u16();
        int serverVersion = r.u16();
        long retry = r.u32();
        if (!contains(ERROR_CODES, code)) {
            throw malformed("error code not in subset");
        }
        if (retry > 5000) {
            throw malformed("retryAfterMs out of range");
        }
        return new Messages.Error(code, serverVersion, retry);
    }

    // ------------------------------------------------------------------ C2S parsers

    public static Messages.ClientHello parseClientHello(byte[] frame) throws ProtocolFormatException {
        requireHeader(frame, Protocol.C2S_CLIENT_HELLO);
        R r = new R(frame, 7);
        int localeLen = r.u8();
        if (localeLen < 2 || localeLen > 32) {
            throw malformed("locale length");
        }
        String locale = ascii(r.bytes(localeLen), "locale");
        for (int i = 0; i < locale.length(); i++) {
            char c = locale.charAt(i);
            if (!((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-')) {
                throw malformed("locale charset");
            }
        }
        int preferred = r.u8();
        if (preferred > 2) {
            throw malformed("preferredUiMode out of range");
        }
        int verLen = r.u8();
        if (verLen < 1 || verLen > 32) {
            throw malformed("clientModVersion length");
        }
        String ver = ascii(r.bytes(verLen), "clientModVersion");
        for (int i = 0; i < ver.length(); i++) {
            char c = ver.charAt(i);
            if (!((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '+' || c == '-')) {
                throw malformed("clientModVersion charset");
            }
        }
        r.expectEnd();
        return new Messages.ClientHello(Protocol.VERSION, locale, preferred, ver);
    }

    private static String ascii(byte[] data, String what) throws ProtocolFormatException {
        for (byte b : data) {
            if (b < 0x20 || b > 0x7E) {
                throw malformed(what + " is not printable ASCII");
            }
        }
        return new String(data, StandardCharsets.US_ASCII);
    }

    public static Messages.ModeSwitch parseModeSwitch(byte[] frame) throws ProtocolFormatException {
        requireHeader(frame, Protocol.C2S_MODE_SWITCH);
        if (frame.length != 8) {
            throw malformed("mode switch length");
        }
        int requested = frame[7] & 0xFF;
        if (requested != Protocol.UI_MODE_GUI && requested != Protocol.UI_MODE_CHAT) {
            throw malformed("invalid requestedMode");
        }
        return new Messages.ModeSwitch(requested);
    }

    public static Messages.AuthSubmit parseAuthSubmit(byte[] frame) throws ProtocolFormatException {
        requireHeader(frame, Protocol.C2S_AUTH_SUBMIT);
        if (frame.length < Protocol.AUTH_SUBMIT_BASE_LENGTH) {
            throw malformed("auth submit too short");
        }
        R r = new R(frame, 7);
        long requestId = r.u64();
        int rsaLen = r.u16();
        if (rsaLen != Protocol.RSA_CIPHERTEXT_LENGTH) {
            throw malformed("rsaCiphertextLen must be 256");
        }
        byte[] rsaCt = r.bytes(rsaLen);
        byte[] iv = r.bytes(Protocol.IV_LENGTH);
        int ctLen = r.u16();
        if (ctLen < Protocol.CIPHERTEXT_MIN || ctLen > Protocol.CIPHERTEXT_MAX) {
            throw malformed("ciphertextLen out of range");
        }
        if (r.remaining() != ctLen) {
            throw malformed("ciphertext length mismatch / trailing bytes");
        }
        byte[] ct = r.bytes(ctLen);
        r.expectEnd();
        return new Messages.AuthSubmit(requestId, rsaCt, iv, ct);
    }

    private static void requireHeader(byte[] frame, int type) throws ProtocolFormatException {
        HeaderStatus status = checkHeader(frame, type);
        if (status == HeaderStatus.VERSION_MISMATCH) {
            throw new ProtocolFormatException(ProtocolFormatException.Kind.VERSION_MISMATCH, "protocol version mismatch");
        }
        if (status != HeaderStatus.OK) {
            throw malformed("bad common header");
        }
    }

    private static boolean contains(int[] values, int code) {
        for (int v : values) {
            if (v == code) {
                return true;
            }
        }
        return false;
    }
}
