package io.github.codfish789.unilogin.core.crypto;

import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ProtocolFormatException;
import io.github.codfish789.unilogin.core.util.Bytes;
import io.github.codfish789.unilogin.core.util.StrictUtf8;

/**
 * Builds and opens the encrypted AuthSubmit envelope (RSA-OAEP-SHA-256 key wrap + AES-128-GCM).
 * Plaintext = nonce[16] || requestId[8] || action[1] || usernameLen[1] || username ||
 * passwordLen[2] || password. AAD = "unilogin:auth:v1" || requestId.
 */
public final class AuthSubmitCrypto {
    private AuthSubmitCrypto() {
    }

    /** Raised when RSA/AES decryption fails (maps to ERR_DECRYPT_FAILED 17). */
    public static final class DecryptFailure extends Exception {
        private static final long serialVersionUID = 1L;

        public DecryptFailure() {
            super("decrypt failed");
        }
    }

    /** Raised when decrypted plaintext is structurally invalid (maps to ERR_BAD_REQUEST 18). */
    public static final class PlaintextMalformed extends Exception {
        private static final long serialVersionUID = 1L;

        public PlaintextMalformed(String message) {
            super(message);
        }
    }

    /** Result of client-side submission construction (password material is the caller's). */
    public static final class BuiltSubmit {
        public final long requestId;
        public final byte[] appFrame;
        public final byte[] aesKey;
        public final byte[] iv;
        public final byte[] plaintext;
        public final byte[] ciphertextAndTag;
        public final byte[] rsaCiphertext;

        BuiltSubmit(long requestId, byte[] appFrame, byte[] aesKey, byte[] iv, byte[] plaintext,
                    byte[] ciphertextAndTag, byte[] rsaCiphertext) {
            this.requestId = requestId;
            this.appFrame = appFrame;
            this.aesKey = aesKey;
            this.iv = iv;
            this.plaintext = plaintext;
            this.ciphertextAndTag = ciphertextAndTag;
            this.rsaCiphertext = rsaCiphertext;
        }
    }

    /** Clear-text fields of an opened submission. */
    public static final class Opened {
        public final byte[] nonce;
        public final long requestId;
        public final int action;
        public final String username;
        public final byte[] password;
        public final byte[] rawPlaintext;

        Opened(byte[] nonce, long requestId, int action, String username, byte[] password, byte[] rawPlaintext) {
            this.nonce = nonce;
            this.requestId = requestId;
            this.action = action;
            this.username = username;
            this.password = password;
            this.rawPlaintext = rawPlaintext;
        }

        /** Best-effort zeroing of decrypted password/plaintext buffers. */
        public void wipe() {
            Bytes.zero(password);
            Bytes.zero(rawPlaintext);
        }
    }

    /** Builds the plaintext layout (server-side helper for tests and client). */
    public static byte[] buildPlaintext(byte[] nonce, long requestId, int action, String username, byte[] password) {
        byte[] user = username.getBytes(StandardCharsets.UTF_8);
        if (user.length < 1 || user.length > Protocol.USERNAME_MAX_BYTES) {
            throw new IllegalArgumentException("username length out of range");
        }
        if (password.length < 0 || password.length > Protocol.PASSWORD_MAX_BYTES) {
            throw new IllegalArgumentException("password length out of range");
        }
        // Layout: nonce(16) + requestId(8) + action(1) + usernameLen(1) + username + passwordLen(2) + password
        // = 28 + L_user + L_pw (contract errata main@95845ea)
        byte[] out = new byte[28 + user.length + password.length];
        int p = 0;
        System.arraycopy(nonce, 0, out, p, 16);
        p += 16;
        for (int i = 0; i < 8; i++) {
            out[p++] = (byte) (requestId >>> (56 - 8 * i));
        }
        out[p++] = (byte) action;
        out[p++] = (byte) user.length;
        System.arraycopy(user, 0, out, p, user.length);
        p += user.length;
        out[p++] = (byte) (password.length >>> 8);
        out[p++] = (byte) password.length;
        System.arraycopy(password, 0, out, p, password.length);
        return out;
    }

    /**
     * Client-side: builds the complete appFrame (no transport discriminator) for an AuthSubmit.
     */
    public static BuiltSubmit buildSubmit(RSAPublicKey serverKey, byte[] nonce, long requestId, int action,
                                          String username, byte[] password) {
        byte[] aesKey = Crypto.randomBytes(Protocol.AES_KEY_LENGTH);
        byte[] iv = Crypto.randomBytes(Protocol.IV_LENGTH);
        byte[] plaintext = buildPlaintext(nonce, requestId, action, username, password);
        byte[] aad = Crypto.aad(requestId);
        byte[] ct = Crypto.aesGcmEncrypt(aesKey, iv, aad, plaintext);
        byte[] rsaCt = Crypto.rsaOaepEncrypt(serverKey, aesKey);
        byte[] frame = ProtocolCodec.authSubmit(requestId, rsaCt, iv, ct);
        return new BuiltSubmit(requestId, frame, aesKey, iv, plaintext, ct, rsaCt);
    }

    /**
     * Worker-side: RSA-OAEP unwraps the AES key, AES-GCM opens the ciphertext and the plaintext
     * structure is validated. Never logs secret material.
     *
     * @param privateKey ephemeral episode key
     * @param clearRequestId outer clear requestId (bound through AAD)
     * @param sessionId     session id used only for diagnostics
     * @param rsaCiphertext 256-byte RSA ciphertext
     * @param iv            12-byte IV
     * @param ciphertext    ciphertext with tag
     * @return opened and structurally validated plaintext
     * @throws DecryptFailure when RSA/AES/tag validation fails
     * @throws PlaintextMalformed when plaintext layout/UTF-8 is invalid
     */
    public static Opened open(PrivateKey privateKey, long clearRequestId, byte[] rsaCiphertext,
                              byte[] iv, byte[] ciphertext) throws DecryptFailure, PlaintextMalformed {
        byte[] aesKey = null;
        byte[] plaintext = null;
        try {
            aesKey = Crypto.rsaOaepDecrypt(privateKey, rsaCiphertext);
            if (aesKey.length != Protocol.AES_KEY_LENGTH) {
                throw new DecryptFailure();
            }
            byte[] aad = Crypto.aad(clearRequestId);
            plaintext = Crypto.aesGcmDecrypt(aesKey, iv, aad, ciphertext);
        } catch (Crypto.CryptoException e) {
            throw new DecryptFailure();
        } finally {
            Bytes.zero(aesKey);
        }
        try {
            return parsePlaintext(plaintext, clearRequestId);
        } catch (PlaintextMalformed e) {
            Bytes.zero(plaintext);
            throw e;
        }
    }

    /**
     * Parses and validates the plaintext structure.
     */
    public static Opened parsePlaintext(byte[] plaintext, long clearRequestId) throws PlaintextMalformed {
        if (plaintext == null || plaintext.length < Protocol.PLAINTEXT_MIN
                || plaintext.length > Protocol.PLAINTEXT_MAX) {
            throw new PlaintextMalformed("plaintext length");
        }
        int p = 0;
        byte[] nonce = new byte[16];
        System.arraycopy(plaintext, p, nonce, p, 16);
        p += 16;
        long innerRequestId = readU64(plaintext, p);
        p += 8;
        if (innerRequestId != clearRequestId) {
            throw new PlaintextMalformed("requestId mismatch");
        }
        int action = plaintext[p++] & 0xFF;
        int userLen = plaintext[p++] & 0xFF;
        if (userLen < 1 || userLen > Protocol.USERNAME_MAX_BYTES || p + userLen > plaintext.length) {
            throw new PlaintextMalformed("usernameLen");
        }
        byte[] userBytes = new byte[userLen];
        System.arraycopy(plaintext, p, userBytes, 0, userLen);
        p += userLen;
        String username = StrictUtf8.decode(userBytes);
        if (username == null || username.isEmpty()) {
            throw new PlaintextMalformed("username UTF-8");
        }
        if (p + 2 > plaintext.length) {
            throw new PlaintextMalformed("passwordLen missing");
        }
        int pwLen = ((plaintext[p] & 0xFF) << 8) | (plaintext[p + 1] & 0xFF);
        p += 2;
        if (pwLen < 0 || pwLen > Protocol.PASSWORD_MAX_BYTES || p + pwLen != plaintext.length) {
            throw new PlaintextMalformed("passwordLen");
        }
        byte[] password = new byte[pwLen];
        System.arraycopy(plaintext, p, password, 0, pwLen);
        if (StrictUtf8.decode(password) == null) {
            Bytes.zero(password);
            throw new PlaintextMalformed("password UTF-8");
        }
        return new Opened(nonce, innerRequestId, action, username, password, plaintext);
    }

    private static long readU64(byte[] b, int off) {
        long v = 0;
        for (int i = 0; i < 8; i++) {
            v = (v << 8) | (b[off + i] & 0xFFL);
        }
        return v;
    }
}
