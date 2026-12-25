package io.github.codfish789.unilogin.crypto;

import org.mindrot.jbcrypt.BCrypt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * BCrypt-SHA256 password storage, format {@code $unilogin$bcrypt-sha256$<cost>$<salt22><hash31>} (80 chars).
 * Pre-hash is {@code Base64(SHA-256(UTF-8(password)))} (44 ASCII chars) fed to BCrypt 2a.
 * Pure-Java BCrypt via jBCrypt 0.4; never logs passwords, pre-hashes or stored strings.
 */
public final class PasswordHasher {
    public static final String PREFIX = "$unilogin$bcrypt-sha256$";
    public static final int MIN_COST = 10;
    public static final int MAX_COST = 14;
    public static final int STORED_LENGTH = 80;
    private static final String BCRYPT_ALPHABET = "./ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {
    }

    /** {@code Base64(SHA-256(UTF-8(password)))}: 44 ASCII characters, standard Base64 with padding. */
    public static String prehash(String password) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(password.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Standard BCrypt base64 encoding of the first {@code len} bytes into 22 chars (bcrypt alphabet). */
    static String encodeBcryptSalt(byte[] data, int len) {
        StringBuilder sb = new StringBuilder(22);
        int off = 0;
        while (off < len) {
            int c1 = data[off++] & 0xff;
            sb.append(BCRYPT_ALPHABET.charAt((c1 >> 2) & 0x3f));
            c1 = (c1 & 0x03) << 4;
            if (off >= len) {
                sb.append(BCRYPT_ALPHABET.charAt(c1 & 0x3f));
                break;
            }
            int c2 = data[off++] & 0xff;
            c1 |= (c2 >> 4) & 0x0f;
            sb.append(BCRYPT_ALPHABET.charAt(c1 & 0x3f));
            c1 = (c2 & 0x0f) << 2;
            if (off >= len) {
                sb.append(BCRYPT_ALPHABET.charAt(c1 & 0x3f));
                break;
            }
            int c3 = data[off++] & 0xff;
            c1 |= (c3 >> 6) & 0x03;
            sb.append(BCRYPT_ALPHABET.charAt(c1 & 0x3f));
            sb.append(BCRYPT_ALPHABET.charAt(c3 & 0x3f));
        }
        return sb.toString();
    }

    /** Generates a fresh 16-byte salt and returns its 22-char BCrypt encoding. */
    public static String generateBcryptSalt() {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        String encoded = encodeBcryptSalt(salt, 16);
        java.util.Arrays.fill(salt, (byte) 0);
        return encoded;
    }

    /** Number of characters in the bcrypt body (salt22 + hash31). */
    private static final int BODY_LENGTH = 53;

    /** Hashes a password with a fresh random salt at the given cost (10..14). */
    public static String hash(String password, int cost) {
        if (cost < MIN_COST || cost > MAX_COST) {
            throw new IllegalArgumentException("bcrypt cost must be within 10..14");
        }
        return hashWithSalt22(password, cost, generateBcryptSalt());
    }

    /** Deterministic helper for tests: hashes using a given 22-char bcrypt salt. */
    public static String hashWithSalt22(String password, int cost, String salt22) {
        if (salt22 == null || salt22.length() != 22 || !isBcryptBody(salt22)) {
            throw new IllegalArgumentException("salt22 must be 22 bcrypt-alphabet characters");
        }
        String bcrypt = BCrypt.hashpw(prehash(password), "$2a$" + twoDigit(cost) + "$" + salt22);
        // bcrypt = "$2a$12$" (7 chars) + 53-char body
        String body = bcrypt.substring(7);
        String stored = PREFIX + twoDigit(cost) + "$" + body;
        if (stored.length() != STORED_LENGTH || !isWellFormed(stored)) {
            throw new IllegalStateException("internal error: generated hash does not match storage format");
        }
        return stored;
    }

    private static String twoDigit(int cost) {
        return cost < 10 ? "0" + cost : Integer.toString(cost);
    }

    /** Verifies a password against a stored {@code $unilogin$bcrypt-sha256$...} string. */
    public static boolean verify(String password, String stored) {
        if (password == null || stored == null || !isWellFormed(stored)) {
            return false;
        }
        int cost = costOf(stored);
        String body = stored.substring(PREFIX.length() + 3); // skip prefix + 2-digit cost + '$'
        String bcrypt = "$2a$" + twoDigit(cost) + "$" + body;
        try {
            return BCrypt.checkpw(prehash(password), bcrypt);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Whether the string has the exact BCrypt-SHA256 storage format (80 chars, valid cost and alphabet). */
    public static boolean isWellFormed(String stored) {
        if (stored == null || stored.length() != STORED_LENGTH || !stored.startsWith(PREFIX)) {
            return false;
        }
        int afterPrefix = PREFIX.length();
        if (stored.charAt(afterPrefix + 2) != '$') {
            return false;
        }
        char c0 = stored.charAt(afterPrefix);
        char c1 = stored.charAt(afterPrefix + 1);
        if (c0 < '0' || c0 > '9' || c1 < '0' || c1 > '9') {
            return false;
        }
        int cost = (c0 - '0') * 10 + (c1 - '0');
        if (cost < MIN_COST || cost > MAX_COST) {
            return false;
        }
        String body = stored.substring(afterPrefix + 3);
        return body.length() == BODY_LENGTH && isBcryptBody(body);
    }

    private static boolean isBcryptBody(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (BCRYPT_ALPHABET.indexOf(text.charAt(i)) < 0) {
                return false;
            }
        }
        return true;
    }

    /** Returns the cost encoded in a well-formed string, or -1 if malformed. */
    public static int costOf(String stored) {
        if (!isWellFormed(stored)) {
            return -1;
        }
        int afterPrefix = PREFIX.length();
        return (stored.charAt(afterPrefix) - '0') * 10 + (stored.charAt(afterPrefix + 1) - '0');
    }
}
