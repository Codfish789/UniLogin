package io.github.codfish789.unilogin.core.password;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.mindrot.jbcrypt.BCrypt;

import io.github.codfish789.unilogin.core.crypto.Crypto;

/**
 * BCrypt-SHA256 password hashing ("$unilogin$bcrypt-sha256$&lt;cost&gt;$&lt;salt22&gt;&lt;hash31&gt;$",
 * 80 characters). Pre-hash = Base64(SHA-256(UTF-8(password))) as 44 ASCII bytes, which removes the
 * 72-byte BCrypt truncation. Salt is 16 random bytes (bcrypt base64, 22 chars), cost 10..14.
 */
public final class PasswordHasher {
    public static final String PREFIX = "$unilogin$bcrypt-sha256$";
    private static final Pattern STORED = Pattern.compile("^\\$unilogin\\$bcrypt-sha256\\$(1[0-4])\\$([./A-Za-z0-9]{53})$");
    private static final String BCRYPT_ALPHABET = "./ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    public static final int MIN_COST = 10;
    public static final int MAX_COST = 14;
    public static final int DEFAULT_COST = 12;

    private PasswordHasher() {
    }

    /**
     * prehash = Base64(SHA-256(UTF-8(password))) as a 44-character ASCII string.
     */
    public static String prehash(byte[] passwordBytes) {
        return Base64.getEncoder().encodeToString(Crypto.sha256(passwordBytes));
    }

    /**
     * Hashes a password with a fresh random salt at the given cost.
     *
     * @param passwordBytes raw password bytes
     * @param cost bcrypt cost 10..14
     * @return canonical 80-character storage string
     */
    public static String hash(byte[] passwordBytes, int cost) {
        if (cost < MIN_COST || cost > MAX_COST) {
            throw new IllegalArgumentException("bcrypt cost out of range");
        }
        return hashWithSalt(passwordBytes, cost, Crypto.secureRandom());
    }

    /**
     * Deterministic helper for tests/KAT: hashes using the supplied random source for salt.
     */
    public static String hashWithSalt(byte[] passwordBytes, int cost, SecureRandom random) {
        String pre = prehash(passwordBytes);
        String saltWithPrefix = BCrypt.gensalt(cost, random); // $2a$12$<22 chars>
        String full = BCrypt.hashpw(pre, saltWithPrefix);     // $2a$12$<53 chars>
        String body = full.substring(7);
        return PREFIX + cost + "$" + body;
    }

    /**
     * Recomputes the canonical storage string for the KAT from a raw 16-byte salt.
     *
     * @param passwordBytes raw password
     * @param cost bcrypt cost
     * @param salt16 raw 16-byte salt
     * @return canonical storage string
     */
    public static String hashWithRawSalt(byte[] passwordBytes, int cost, byte[] salt16) {
        if (salt16.length != 16) {
            throw new IllegalArgumentException("salt must be 16 bytes");
        }
        String pre = prehash(passwordBytes);
        String salt22 = encodeBcryptBase64(salt16);
        String saltWithPrefix = "$2a$" + (cost < 10 ? "0" + cost : String.valueOf(cost)) + "$" + salt22;
        String full = BCrypt.hashpw(pre, saltWithPrefix);
        String body = full.substring(7);
        return PREFIX + cost + "$" + body;
    }

    /**
     * Encodes 16 bytes using the bcrypt base64 alphabet (22 characters, no padding), matching
     * jBCrypt's salt generation.
     */
    public static String encodeBcryptBase64(byte[] salt16) {
        StringBuilder sb = new StringBuilder(22);
        int i = 0;
        while (i < 16) {
            int c1 = salt16[i++] & 0xFF;
            sb.append(BCRYPT_ALPHABET.charAt(c1 >> 2));
            c1 = (c1 & 0x03) << 4;
            if (i >= 16) {
                sb.append(BCRYPT_ALPHABET.charAt(c1));
                break;
            }
            int c2 = salt16[i++] & 0xFF;
            c1 |= c2 >> 4;
            sb.append(BCRYPT_ALPHABET.charAt(c1));
            c1 = (c2 & 0x0F) << 2;
            if (i >= 16) {
                sb.append(BCRYPT_ALPHABET.charAt(c1));
                break;
            }
            c2 = salt16[i++] & 0xFF;
            c1 |= c2 >> 6;
            sb.append(BCRYPT_ALPHABET.charAt(c1));
            sb.append(BCRYPT_ALPHABET.charAt(c2 & 0x3F));
        }
        return sb.toString();
    }

    /**
     * Whether the stored value matches the canonical storage format.
     */
    public static boolean isValidFormat(String stored) {
        return stored != null && stored.length() == 80 && STORED.matcher(stored).matches();
    }

    /**
     * Extracts the cost from a valid stored string.
     *
     * @param stored storage string
     * @return cost 10..14
     * @throws IllegalArgumentException if the format is invalid
     */
    public static int costOf(String stored) {
        Matcher m = STORED.matcher(stored == null ? "" : stored);
        if (!m.matches()) {
            throw new IllegalArgumentException("invalid stored hash format");
        }
        return Integer.parseInt(m.group(1));
    }

    /**
     * Verifies a password against a stored string. Reads the cost from the stored value.
     * Invalid/corrupt stored strings return {@code false} (callers treat corruption as fail-closed).
     *
     * @param passwordBytes raw password bytes
     * @param stored canonical storage string
     * @return true when the password matches
     */
    public static boolean verify(byte[] passwordBytes, String stored) {
        Matcher m = STORED.matcher(stored == null ? "" : stored);
        if (!m.matches()) {
            return false;
        }
        String cost = m.group(1);
        String body = m.group(2);
        String pre = prehash(passwordBytes);
        try {
            return BCrypt.checkpw(pre, "$2a$" + cost + "$" + body);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Whether a successfully verified hash should be re-hashed at the configured target cost.
     */
    public static boolean needsUpgrade(String stored, int targetCost) {
        try {
            return costOf(stored) < targetCost;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** UTF-8 bytes of the prehash as used by the bcrypt input. */
    public static byte[] prehashBytes(byte[] passwordBytes) {
        return prehash(passwordBytes).getBytes(StandardCharsets.US_ASCII);
    }
}
