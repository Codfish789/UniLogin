package io.github.codfish789.unilogin.core.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import java.security.spec.MGF1ParameterSpec;

/**
 * JCA primitives for Protocol v1: RSA-2048 OAEP-SHA-256 (MGF1-SHA-256) and AES-128-GCM.
 * Only algorithms available on Java 8..25 are used. The OAEP parameter spec is always explicit
 * because the JCA default MGF1 is SHA-1 and would be incompatible with the contract.
 */
public final class Crypto {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte[] AAD_LABEL = "unilogin:auth:v1".getBytes(StandardCharsets.US_ASCII);
    private static final int RSA_BITS = 2048;
    private static final int GCM_TAG_BITS = 128;

    private Crypto() {
    }

    /** Unchecked wrapper for JCA failures (never carries secret material in its message). */
    public static final class CryptoException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public CryptoException(String message) {
            super(message);
        }

        public CryptoException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static SecureRandom secureRandom() {
        return RANDOM;
    }

    public static byte[] randomBytes(int length) {
        byte[] out = new byte[length];
        RANDOM.nextBytes(out);
        return out;
    }

    public static OAEPParameterSpec oaepSpec() {
        return new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);
    }

    public static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(RSA_BITS, RANDOM);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new CryptoException("RSA key generation failed", e);
        }
    }

    public static byte[] encodeSpki(PublicKey publicKey) {
        return publicKey.getEncoded();
    }

    /**
     * Parses and validates an X.509 SPKI RSA public key: must be RSA and exactly 2048 bits.
     *
     * @param der encoded key
     * @return parsed RSA public key
     * @throws CryptoException when the encoding is invalid or not a 2048-bit RSA key
     */
    public static RSAPublicKey parseRsaPublicKeySpki(byte[] der) {
        if (der == null || der.length < 256 || der.length > 512) {
            throw new CryptoException("invalid RSA public key length");
        }
        try {
            KeyFactory factory = KeyFactory.getInstance("RSA");
            PublicKey key = factory.generatePublic(new X509EncodedKeySpec(der));
            if (!(key instanceof RSAPublicKey)) {
                throw new CryptoException("public key is not RSA");
            }
            RSAPublicKey rsa = (RSAPublicKey) key;
            if (rsa.getModulus().bitLength() != RSA_BITS) {
                throw new CryptoException("RSA modulus is not 2048 bits");
            }
            if (rsa.getPublicExponent() == null || rsa.getPublicExponent().signum() <= 0) {
                throw new CryptoException("invalid RSA exponent");
            }
            return rsa;
        } catch (GeneralSecurityException e) {
            throw new CryptoException("invalid RSA public key encoding", e);
        }
    }

    public static byte[] rsaOaepEncrypt(PublicKey publicKey, byte[] data) {
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
            cipher.init(Cipher.ENCRYPT_MODE, publicKey, oaepSpec());
            byte[] out = cipher.doFinal(data);
            if (out.length != 256) {
                throw new CryptoException("unexpected RSA ciphertext length");
            }
            return out;
        } catch (GeneralSecurityException e) {
            throw new CryptoException("RSA encryption failed", e);
        }
    }

    public static byte[] rsaOaepDecrypt(PrivateKey privateKey, byte[] ciphertext) {
        if (ciphertext == null || ciphertext.length != 256) {
            throw new CryptoException("invalid RSA ciphertext length");
        }
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
            cipher.init(Cipher.DECRYPT_MODE, privateKey, oaepSpec());
            return cipher.doFinal(ciphertext);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("RSA decryption failed", e);
        }
    }

    public static byte[] aesGcmEncrypt(byte[] key, byte[] iv, byte[] aad, byte[] plaintext) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(aad);
            return cipher.doFinal(plaintext);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("AES-GCM encryption failed", e);
        }
    }

    public static byte[] aesGcmDecrypt(byte[] key, byte[] iv, byte[] aad, byte[] ciphertextWithTag) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(aad);
            return cipher.doFinal(ciphertextWithTag);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("AES-GCM decryption failed", e);
        }
    }

    /** AAD = "unilogin:auth:v1" || requestId(u64be). */
    public static byte[] aad(long requestId) {
        byte[] out = new byte[24];
        System.arraycopy(AAD_LABEL, 0, out, 0, 16);
        for (int i = 0; i < 8; i++) {
            out[16 + i] = (byte) (requestId >>> (56 - 8 * i));
        }
        return out;
    }

    public static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (GeneralSecurityException e) {
            throw new CryptoException("SHA-256 unavailable", e);
        }
    }

    public static String base64(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    public static byte[] base64Decode(String text) {
        try {
            return Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException e) {
            throw new CryptoException("invalid base64", e);
        }
    }
}
