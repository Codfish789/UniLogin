package io.github.codfish789.unilogin.crypto;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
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
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

/**
 * Protocol v1 cryptography primitives: RSA-2048 OAEP-SHA-256 (explicit MGF1-SHA-256) and
 * AES-128-GCM with 12-byte IV and 128-bit tag. Uses only standard JCA APIs available on Java 8+.
 * None of these methods log their inputs or outputs.
 */
public final class CryptoUtil {
    /** AAD label, 16 ASCII bytes: {@code unilogin:auth:v1}. */
    public static final byte[] AAD_LABEL = "unilogin:auth:v1".getBytes(StandardCharsets.US_ASCII);
    public static final int RSA_BITS = 2048;
    public static final int RSA_CIPHERTEXT_LENGTH = 256;
    public static final int AES_KEY_LENGTH = 16;
    public static final int GCM_IV_LENGTH = 12;
    public static final int GCM_TAG_BITS = 128;
    public static final int GCM_TAG_LENGTH = 16;
    public static final int AAD_LENGTH = 24;
    private static final BigInteger RSA_PUBLIC_EXPONENT = BigInteger.valueOf(65537);

    private static final SecureRandom RANDOM = new SecureRandom();

    private CryptoUtil() {
    }

    /** Explicit OAEP parameters: SHA-256 hash, MGF1 with SHA-256, empty label. */
    public static OAEPParameterSpec oaepSpec() {
        return new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);
    }

    /** Generates a fresh 2048-bit RSA key pair (exponent 65537). Call on a crypto worker thread. */
    public static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(RSA_BITS, RANDOM);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new CryptoException("RSA key generation failed", e);
        }
    }

    /** Standard X.509 SubjectPublicKeyInfo DER encoding of a public key. */
    public static byte[] encodePublicKey(PublicKey key) {
        return key.getEncoded();
    }

    /**
     * Parses and validates an X.509 SPKI DER RSA public key for protocol use: RSA, modulus 2048 bits,
     * public exponent 65537.
     *
     * @throws CryptoException if malformed or not an acceptable RSA-2048 key
     */
    public static RSAPublicKey parseRsaPublicKey(byte[] der) {
        try {
            PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
            if (!(key instanceof RSAPublicKey rsa)) {
                throw new CryptoException("not an RSA public key", null);
            }
            if (rsa.getModulus().bitLength() != RSA_BITS) {
                throw new CryptoException("RSA modulus is not 2048 bits", null);
            }
            if (!RSA_PUBLIC_EXPONENT.equals(rsa.getPublicExponent())) {
                throw new CryptoException("unexpected RSA public exponent", null);
            }
            return rsa;
        } catch (CryptoException e) {
            throw e;
        } catch (Exception e) {
            throw new CryptoException("invalid RSA public key", e);
        }
    }

    /** Parses a PKCS#8 private key (test vectors only; production keys are generated in memory). */
    public static RSAPrivateKey parseRsaPrivateKeyPkcs8(byte[] pkcs8) {
        try {
            PrivateKey key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
            if (!(key instanceof RSAPrivateKey rsa)) {
                throw new CryptoException("not an RSA private key", null);
            }
            return rsa;
        } catch (Exception e) {
            throw new CryptoException("invalid RSA private key", e);
        }
    }

    /** RSA-OAEP-SHA-256(MGF1-SHA-256) encryption of a 16-byte AES key. Returns exactly 256 bytes. */
    public static byte[] rsaOaepEncrypt(PublicKey publicKey, byte[] aesKey16) {
        if (aesKey16 == null || aesKey16.length != AES_KEY_LENGTH) {
            throw new IllegalArgumentException("AES key must be exactly 16 bytes");
        }
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
            cipher.init(Cipher.ENCRYPT_MODE, publicKey, oaepSpec());
            byte[] out = cipher.doFinal(aesKey16);
            if (out.length != RSA_CIPHERTEXT_LENGTH) {
                throw new CryptoException("unexpected RSA ciphertext length", null);
            }
            return out;
        } catch (CryptoException e) {
            throw e;
        } catch (Exception e) {
            throw new CryptoException("RSA-OAEP encryption failed", e);
        }
    }

    /**
     * RSA-OAEP-SHA-256(MGF1-SHA-256) decryption. Returns the plaintext (caller must verify it is
     * exactly 16 bytes). Any padding/format error is reported as {@link CryptoException} without
     * details, and callers must map all such failures to ERR_DECRYPT_FAILED(17).
     */
    public static byte[] rsaOaepDecrypt(PrivateKey privateKey, byte[] ciphertext) {
        if (ciphertext == null || ciphertext.length != RSA_CIPHERTEXT_LENGTH) {
            throw new CryptoException("invalid RSA ciphertext length", null);
        }
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
            cipher.init(Cipher.DECRYPT_MODE, privateKey, oaepSpec());
            return cipher.doFinal(ciphertext);
        } catch (Exception e) {
            throw new CryptoException("RSA-OAEP decryption failed", null);
        }
    }

    /** AES-128-GCM encryption; returns ciphertext || 16-byte tag. */
    public static byte[] aesGcmEncrypt(byte[] key16, byte[] iv12, byte[] aad, byte[] plaintext) {
        checkGcmParams(key16, iv12);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key16, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv12));
            cipher.updateAAD(aad);
            return cipher.doFinal(plaintext);
        } catch (Exception e) {
            throw new CryptoException("AES-GCM encryption failed", e);
        }
    }

    /** AES-128-GCM decryption; input is ciphertext || 16-byte tag. All failures are CryptoException. */
    public static byte[] aesGcmDecrypt(byte[] key16, byte[] iv12, byte[] aad, byte[] ciphertextAndTag) {
        checkGcmParams(key16, iv12);
        if (ciphertextAndTag == null || ciphertextAndTag.length < GCM_TAG_LENGTH) {
            throw new CryptoException("invalid AES-GCM ciphertext", null);
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key16, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv12));
            cipher.updateAAD(aad);
            return cipher.doFinal(ciphertextAndTag);
        } catch (Exception e) {
            throw new CryptoException("AES-GCM decryption failed", null);
        }
    }

    private static void checkGcmParams(byte[] key16, byte[] iv12) {
        if (key16 == null || key16.length != AES_KEY_LENGTH) {
            throw new IllegalArgumentException("AES key must be exactly 16 bytes");
        }
        if (iv12 == null || iv12.length != GCM_IV_LENGTH) {
            throw new IllegalArgumentException("GCM IV must be exactly 12 bytes");
        }
    }

    /** AAD = AAD_LABEL (16 B) || requestId (u64 big-endian). Always 24 bytes. */
    public static byte[] aad(long requestId) {
        byte[] out = new byte[AAD_LENGTH];
        System.arraycopy(AAD_LABEL, 0, out, 0, 16);
        for (int i = 0; i < 8; i++) {
            out[16 + i] = (byte) (requestId >>> (56 - 8 * i));
        }
        return out;
    }

    public static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new CryptoException("SHA-256 unavailable", e);
        }
    }

    public static String sha256Hex(byte[] data) {
        return hex(sha256(data));
    }

    public static String hex(byte[] data) {
        return HexFormat.of().formatHex(data);
    }

    public static byte[] unhex(String hex) {
        return HexFormat.of().parseHex(hex);
    }

    public static String base64(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    public static byte[] unbase64(String text) {
        return Base64.getDecoder().decode(text);
    }

    public static byte[] randomBytes(int length) {
        byte[] out = new byte[length];
        RANDOM.nextBytes(out);
        return out;
    }

    /** Random non-zero u64 (requestId). */
    public static long randomNonZeroLong() {
        long v;
        do {
            v = RANDOM.nextLong();
        } while (v == 0L);
        return v;
    }

    /** Automatic-free constant-time comparison for equal-length byte arrays. */
    public static boolean constantTimeEquals(byte[] a, byte[] b) {
        if (a == null || b == null || a.length != b.length) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length; i++) {
            diff |= a[i] ^ b[i];
        }
        return diff == 0;
    }

    /** Best-effort zeroisation of a byte array. */
    public static void wipe(byte[] data) {
        if (data != null) {
            Arrays.fill(data, (byte) 0);
        }
    }

    /** Best-effort zeroisation of a char array. */
    public static void wipe(char[] data) {
        if (data != null) {
            Arrays.fill(data, '\0');
        }
    }

    /** Unchecked crypto failure; messages never include key material. */
    public static final class CryptoException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public CryptoException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
