package io.github.codfish789.unilogin.protocol;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

/**
 * JCA-only transport cryptography for UniLogin Protocol v1 (PROTOCOL.md section 5).
 *
 * <ul>
 *   <li>RSA-2048 OAEP with SHA-256 and <b>explicit</b> MGF1-SHA-256 (SunJCE's default
 *       {@code OAEPWithSHA-256AndMGF1Padding} uses MGF1-SHA-1 and is incompatible).</li>
 *   <li>AES-128-GCM, 16-byte key, 12-byte IV, 128-bit tag appended to ciphertext.</li>
 *   <li>AAD = ASCII {@code "unilogin:auth:v1"} (16 bytes) || requestId (u64 big-endian).</li>
 * </ul>
 *
 * <p>Java 8 compatible, no {@code sun.*}, no unlimited-strength policy required.</p>
 */
public final class Crypto {

    public static final int RSA_BITS = 2048;
    public static final int RSA_CIPHERTEXT_BYTES = 256;
    public static final int AES_KEY_BYTES = 16;
    public static final int GCM_IV_BYTES = 12;
    public static final int GCM_TAG_BITS = 128;
    public static final int GCM_TAG_BYTES = 16;
    public static final int NONCE_BYTES = 16;
    public static final byte[] AAD_LABEL = "unilogin:auth:v1".getBytes(StandardCharsets.US_ASCII);

    private static final SecureRandom RANDOM = new SecureRandom();

    private Crypto() {
    }

    public static byte[] randomBytes(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }

    public static long randomNonZeroLong() {
        long v;
        do {
            v = RANDOM.nextLong();
        } while (v == 0L);
        return v;
    }

    public static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(RSA_BITS, RANDOM);
            return gen.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("RSA-2048 key generation unavailable", e);
        }
    }

    /** Encode an RSA public key as X.509 SubjectPublicKeyInfo DER. */
    public static byte[] publicKeyDer(PublicKey key) {
        byte[] der = key.getEncoded();
        return der == null ? null : der.clone();
    }

    /**
     * Parse and validate an X.509 SPKI DER RSA public key: must be RSA, modulus exactly 2048 bits,
     * public exponent 65537 or another odd value > 1. Throws on any violation.
     */
    public static RSAPublicKey parseRsaPublicKey(byte[] der) throws GeneralSecurityException {
        if (der == null || der.length < 256 || der.length > 512) {
            throw new GeneralSecurityException("invalid RSA public key DER length");
        }
        KeyFactory kf = KeyFactory.getInstance("RSA");
        PublicKey key = kf.generatePublic(new X509EncodedKeySpec(der));
        if (!(key instanceof RSAPublicKey)) {
            throw new GeneralSecurityException("not an RSA public key");
        }
        RSAPublicKey rsa = (RSAPublicKey) key;
        if (rsa.getModulus() == null || rsa.getModulus().bitLength() != RSA_BITS) {
            throw new GeneralSecurityException("RSA modulus must be 2048 bits");
        }
        if (rsa.getPublicExponent() == null || rsa.getPublicExponent().signum() <= 0
                || rsa.getPublicExponent().intValue() < 3 || rsa.getPublicExponent().testBit(0) == false) {
            throw new GeneralSecurityException("invalid RSA public exponent");
        }
        return rsa;
    }

    private static Cipher rsaCipher(int mode, java.security.Key key, boolean encrypt)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
        OAEPParameterSpec spec = new OAEPParameterSpec(
                "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);
        cipher.init(mode, key, spec);
        return cipher;
    }

    /** Encrypt a 16-byte AES key with RSA-OAEP-SHA-256/MGF1-SHA-256; output is 256 bytes. */
    public static byte[] rsaEncryptAesKey(RSAPublicKey publicKey, byte[] aesKey) throws GeneralSecurityException {
        if (aesKey == null || aesKey.length != AES_KEY_BYTES) {
            throw new GeneralSecurityException("AES key must be 16 bytes");
        }
        Cipher cipher = rsaCipher(Cipher.ENCRYPT_MODE, publicKey, true);
        byte[] out = cipher.doFinal(aesKey);
        if (out.length != RSA_CIPHERTEXT_BYTES) {
            throw new GeneralSecurityException("unexpected RSA ciphertext length");
        }
        return out;
    }

    /** Decrypt the 256-byte RSA ciphertext and return the 16-byte AES key. */
    public static byte[] rsaDecryptAesKey(RSAPrivateKey privateKey, byte[] ciphertext) throws GeneralSecurityException {
        if (ciphertext == null || ciphertext.length != RSA_CIPHERTEXT_BYTES) {
            throw new GeneralSecurityException("RSA ciphertext must be 256 bytes");
        }
        Cipher cipher = rsaCipher(Cipher.DECRYPT_MODE, privateKey, false);
        byte[] out = cipher.doFinal(ciphertext);
        if (out.length != AES_KEY_BYTES) {
            Arrays.fill(out, (byte) 0);
            throw new GeneralSecurityException("RSA plaintext is not a 16-byte AES key");
        }
        return out;
    }

    /** AAD = ASCII("unilogin:auth:v1") || requestId (u64 big-endian). Always 24 bytes. */
    public static byte[] buildAad(long requestId) {
        byte[] aad = new byte[AAD_LABEL.length + 8];
        System.arraycopy(AAD_LABEL, 0, aad, 0, AAD_LABEL.length);
        for (int i = 0; i < 8; i++) {
            aad[AAD_LABEL.length + i] = (byte) (requestId >>> (56 - 8 * i));
        }
        return aad;
    }

    /** AES-128-GCM encrypt; returns ciphertext || 16-byte tag. */
    public static byte[] aesGcmEncrypt(byte[] key, byte[] iv, byte[] plaintext, byte[] aad)
            throws GeneralSecurityException {
        checkAesParams(key, iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
        cipher.updateAAD(aad);
        return cipher.doFinal(plaintext);
    }

    /** AES-128-GCM decrypt; input is ciphertext || tag. Throws AEADBadTagException on tamper. */
    public static byte[] aesGcmDecrypt(byte[] key, byte[] iv, byte[] ciphertextWithTag, byte[] aad)
            throws GeneralSecurityException {
        checkAesParams(key, iv);
        if (ciphertextWithTag == null || ciphertextWithTag.length < GCM_TAG_BYTES) {
            throw new GeneralSecurityException("ciphertext too short");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
        cipher.updateAAD(aad);
        return cipher.doFinal(ciphertextWithTag);
    }

    private static void checkAesParams(byte[] key, byte[] iv) throws GeneralSecurityException {
        if (key == null || key.length != AES_KEY_BYTES) {
            throw new GeneralSecurityException("AES key must be 16 bytes");
        }
        if (iv == null || iv.length != GCM_IV_BYTES) {
            throw new GeneralSecurityException("GCM IV must be 12 bytes");
        }
    }

    /** SHA-256 of arbitrary bytes (hex helper used by restore snapshots etc.). */
    public static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String sha256Hex(byte[] data) {
        return hex(sha256(data));
    }

    public static String hex(byte[] data) {
        if (data == null) {
            return null;
        }
        char[] digits = "0123456789abcdef".toCharArray();
        char[] out = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            int v = data[i] & 0xFF;
            out[i * 2] = digits[v >>> 4];
            out[i * 2 + 1] = digits[v & 0x0F];
        }
        return new String(out);
    }

    public static byte[] fromHex(String hex) {
        if (hex == null || (hex.length() & 1) != 0) {
            throw new IllegalArgumentException("invalid hex");
        }
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new IllegalArgumentException("invalid hex");
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
