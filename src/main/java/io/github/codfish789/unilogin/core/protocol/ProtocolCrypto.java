package io.github.codfish789.unilogin.core.protocol;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * Protocol v1 cryptography: RSA-2048 OAEP (SHA-256 / MGF1-SHA-256, explicit parameter spec) wrapping
 * a fresh 16-byte AES-128 key, AES-128-GCM (12-byte IV, 128-bit tag) with AAD =
 * {@code "unilogin:auth:v1" || requestId(u64be)}, and the AuthSubmit plaintext layout.
 */
public final class ProtocolCrypto {
    private ProtocolCrypto() {
    }

    public static final String RSA_TRANSFORMATION = "RSA/ECB/OAEPPadding";
    public static final String AES_TRANSFORMATION = "AES/GCM/NoPadding";

    /** Decrypted AuthSubmit plaintext fields. Never log this object or its password. */
    public static final class AuthPlaintext {
        private final byte[] nonce;
        private final long requestId;
        private final int action;
        private final String username;
        private final String password;

        public AuthPlaintext(byte[] nonce, long requestId, int action, String username, String password) {
            this.nonce = nonce;
            this.requestId = requestId;
            this.action = action;
            this.username = username;
            this.password = password;
        }

        public byte[] nonce() { return nonce; }
        public long requestId() { return requestId; }
        public int action() { return action; }
        public String username() { return username; }
        public String password() { return password; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof AuthPlaintext)) return false;
            AuthPlaintext a = (AuthPlaintext) o;
            return requestId == a.requestId && action == a.action && java.util.Arrays.equals(nonce, a.nonce)
                    && java.util.Objects.equals(username, a.username) && java.util.Objects.equals(password, a.password);
        }

        @Override
        public int hashCode() {
            int h = java.util.Arrays.hashCode(nonce);
            h = 31 * h + (int) (requestId ^ (requestId >>> 32));
            h = 31 * h + action;
            h = 31 * h + (username == null ? 0 : username.hashCode());
            h = 31 * h + (password == null ? 0 : password.hashCode());
            return h;
        }

        @Override
        public String toString() {
            return "AuthPlaintext{action=" + action + ", username=" + username + ", password=<redacted>}";
        }
    }

    /** Exception carrying the protocol error code: 17 (decrypt failure) or 18 (bad request). */
    public static final class EnvelopeException extends Exception {
        private final int code;

        public EnvelopeException(int code, String message) {
            super(message);
            this.code = code;
        }

        public int code() {
            return code;
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    public static KeyPair generateRsaKeyPair() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048, new SecureRandom());
        return generator.generateKeyPair();
    }

    public static byte[] encodeSpki(PublicKey key) {
        return key.getEncoded();
    }

    /**
     * Parses an X.509 SPKI DER RSA public key, requiring RSA with exactly a 2048-bit modulus and a
     * sane public exponent.
     */
    public static RSAPublicKey parseRsaPublicKey(byte[] der) throws GeneralSecurityException {
        if (der == null || der.length < ProtocolConstants.RSA_MIN_DER || der.length > ProtocolConstants.RSA_MAX_DER) {
            throw new GeneralSecurityException("rsa key der length");
        }
        PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        if (!(key instanceof RSAPublicKey)) {
            throw new GeneralSecurityException("not an RSA public key");
        }
        RSAPublicKey rsa = (RSAPublicKey) key;
        if (rsa.getModulus() == null || rsa.getModulus().bitLength() != 2048) {
            throw new GeneralSecurityException("rsa modulus is not 2048-bit");
        }
        if (rsa.getPublicExponent() == null || rsa.getPublicExponent().bitLength() > 32
                || rsa.getPublicExponent().signum() <= 0 || !rsa.getPublicExponent().testBit(0)) {
            throw new GeneralSecurityException("rsa public exponent invalid");
        }
        return rsa;
    }

    public static RSAPrivateKey parseRsaPrivateKeyPkcs8(byte[] der) throws GeneralSecurityException {
        PrivateKey key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        if (!(key instanceof RSAPrivateKey)) {
            throw new GeneralSecurityException("not a 2048-bit RSA private key");
        }
        RSAPrivateKey rsa = (RSAPrivateKey) key;
        if (rsa.getModulus().bitLength() != 2048) {
            throw new GeneralSecurityException("not a 2048-bit RSA private key");
        }
        return rsa;
    }

    public static byte[] rsaOaepEncrypt(PublicKey publicKey, byte[] data) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(RSA_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, publicKey, new javax.crypto.spec.OAEPParameterSpec(
                "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, javax.crypto.spec.PSource.PSpecified.DEFAULT));
        return cipher.doFinal(data);
    }

    public static byte[] rsaOaepDecrypt(PrivateKey privateKey, byte[] ciphertext) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(RSA_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, privateKey, new javax.crypto.spec.OAEPParameterSpec(
                "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, javax.crypto.spec.PSource.PSpecified.DEFAULT));
        return cipher.doFinal(ciphertext);
    }

    /** 24-byte AAD = ASCII "unilogin:auth:v1" (16) || requestId u64be (8). */
    public static byte[] aad(long requestId) {
        byte[] out = new byte[ProtocolConstants.AAD_LABEL.length + 8];
        System.arraycopy(ProtocolConstants.AAD_LABEL, 0, out, 0, ProtocolConstants.AAD_LABEL.length);
        for (int i = 0; i < 8; i++) {
            out[ProtocolConstants.AAD_LABEL.length + i] = (byte) (requestId >>> (56 - 8 * i));
        }
        return out;
    }

    public static byte[] aesGcmEncrypt(byte[] key, byte[] iv, byte[] aad, byte[] plaintext) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(ProtocolConstants.TAG_BITS, iv));
        cipher.updateAAD(aad);
        return cipher.doFinal(plaintext);
    }

    public static byte[] aesGcmDecrypt(byte[] key, byte[] iv, byte[] aad, byte[] ciphertextWithTag) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(ProtocolConstants.TAG_BITS, iv));
        cipher.updateAAD(aad);
        return cipher.doFinal(ciphertextWithTag);
    }

    /** Builds the plaintext: nonce(16) || requestId(8) || action(1) || usernameLen(1) || username || passwordLen(2) || password. */
    public static byte[] buildPlaintext(byte[] nonce, long requestId, int action, String username, byte[] passwordBytes) {
        byte[] userBytes = username.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream(64);
        out.write(nonce, 0, nonce.length);
        for (int i = 7; i >= 0; i--) {
            out.write((int) ((requestId >>> (8 * i)) & 0xFF));
        }
        out.write(action & 0xFF);
        out.write(userBytes.length & 0xFF);
        out.write(userBytes, 0, userBytes.length);
        out.write((passwordBytes.length >>> 8) & 0xFF);
        out.write(passwordBytes.length & 0xFF);
        out.write(passwordBytes, 0, passwordBytes.length);
        return out.toByteArray();
    }

    /** Parses and structurally validates AuthSubmit plaintext; never logs content. */
    public static AuthPlaintext parsePlaintext(byte[] plaintext) throws EnvelopeException {
        if (plaintext == null || plaintext.length < ProtocolConstants.MIN_PLAINTEXT_LEN
                || plaintext.length > ProtocolConstants.MAX_PLAINTEXT_LEN) {
            throw new EnvelopeException(ResultCode.ERR_BAD_REQUEST.code(), "plaintext length");
        }
        int pos = 0;
        byte[] nonce = new byte[ProtocolConstants.NONCE_LEN];
        System.arraycopy(plaintext, pos, nonce, pos, nonce.length);
        pos += nonce.length;
        long requestId = 0;
        for (int i = 0; i < 8; i++) {
            requestId = (requestId << 8) | (plaintext[pos + i] & 0xFFL);
        }
        pos += 8;
        int action = plaintext[pos++] & 0xFF;
        int userLen = plaintext[pos++] & 0xFF;
        if (userLen < 1 || userLen > ProtocolConstants.MAX_USERNAME_BYTES || pos + userLen > plaintext.length) {
            throw new EnvelopeException(ResultCode.ERR_BAD_REQUEST.code(), "username length");
        }
        String username = strictUtf8(plaintext, pos, userLen);
        pos += userLen;
        if (pos + 2 > plaintext.length) {
            throw new EnvelopeException(ResultCode.ERR_BAD_REQUEST.code(), "password length field");
        }
        int pwLen = ((plaintext[pos] & 0xFF) << 8) | (plaintext[pos + 1] & 0xFF);
        pos += 2;
        if (pwLen > 128 || pos + pwLen != plaintext.length) {
            throw new EnvelopeException(ResultCode.ERR_BAD_REQUEST.code(), "password length");
        }
        String password = strictUtf8(plaintext, pos, pwLen);
        return new AuthPlaintext(nonce, requestId, action, username, password);
    }

    private static String strictUtf8(byte[] data, int offset, int len) throws EnvelopeException {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(data, offset, len)).toString();
        } catch (CharacterCodingException e) {
            throw new EnvelopeException(ResultCode.ERR_BAD_REQUEST.code(), "invalid utf8");
        }
    }

    /**
     * Builds an AuthSubmit with caller-supplied key material (used by tests and deterministic KATs;
     * production clients use {@link #createAuthSubmit}).
     */
    public static Messages.AuthSubmit createAuthSubmitDeterministic(PublicKey rsaPublic, byte[] nonce, int action,
                                                                    String username, byte[] password, long requestId,
                                                                    byte[] aesKey, byte[] iv) throws GeneralSecurityException {
        byte[] plaintext = buildPlaintext(nonce, requestId, action, username, password);
        byte[] aad = aad(requestId);
        byte[] ciphertext = aesGcmEncrypt(aesKey, iv, aad, plaintext);
        byte[] rsaCiphertext = rsaOaepEncrypt(rsaPublic, aesKey);
        return new Messages.AuthSubmit(requestId, rsaCiphertext, iv, ciphertext);
    }

    /** Client-side submission builder: fresh AES key, IV and non-zero requestId per submission. */
    public static Messages.AuthSubmit createAuthSubmit(PublicKey rsaPublic, byte[] nonce, int action,
                                                       String username, byte[] password, SecureRandom random)
            throws GeneralSecurityException {
        byte[] aesKey = new byte[ProtocolConstants.AES_KEY_LEN];
        byte[] iv = new byte[ProtocolConstants.IV_LEN];
        random.nextBytes(aesKey);
        random.nextBytes(iv);
        long requestId;
        do {
            requestId = random.nextLong();
        } while (requestId == 0L);
        return createAuthSubmitDeterministic(rsaPublic, nonce, action, username, password, requestId, aesKey, iv);
    }

    /**
     * Opens an AuthSubmit envelope: RSA-OAEP unwrap (must yield 16 bytes), AES-GCM decrypt with
     * AAD bound to the clear requestId, then plaintext structure validation.
     *
     * @throws EnvelopeException code 17 on any decrypt/authentication failure, 18 on malformed plaintext
     */
    public static AuthPlaintext openEnvelope(PrivateKey rsaPrivate, Messages.AuthSubmit submit) throws EnvelopeException {
        byte[] aesKey;
        try {
            aesKey = rsaOaepDecrypt(rsaPrivate, submit.rsaCiphertext());
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new EnvelopeException(ResultCode.ERR_DECRYPT_FAILED.code(), "rsa decrypt failed");
        }
        if (aesKey == null || aesKey.length != ProtocolConstants.AES_KEY_LEN) {
            throw new EnvelopeException(ResultCode.ERR_DECRYPT_FAILED.code(), "unwrapped key length");
        }
        byte[] plaintext;
        try {
            plaintext = aesGcmDecrypt(aesKey, submit.iv(), aad(submit.requestId()), submit.ciphertext());
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new EnvelopeException(ResultCode.ERR_DECRYPT_FAILED.code(), "aes gcm failed");
        } finally {
            java.util.Arrays.fill(aesKey, (byte) 0);
        }
        AuthPlaintext parsed = parsePlaintext(plaintext);
        java.util.Arrays.fill(plaintext, (byte) 0);
        if (parsed.requestId() != submit.requestId()) {
            throw new EnvelopeException(ResultCode.ERR_BAD_REQUEST.code(), "requestId mismatch");
        }
        return parsed;
    }
}
