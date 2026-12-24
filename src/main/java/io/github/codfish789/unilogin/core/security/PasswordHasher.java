package io.github.codfish789.unilogin.core.security;

import at.favre.lib.crypto.bcrypt.BCrypt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;

/**
 * BCrypt-SHA256 password hashing in the frozen storage format
 * {@code $unilogin$bcrypt-sha256$<cost>$<salt22><hash31>} (80 characters). The pre-hash is
 * {@code Base64(SHA-256(UTF-8(password)))} (44 ASCII bytes) which is passed as the bcrypt "password"
 * to a 2a-compatible BCrypt implementation. Verification reads the cost from the stored string
 * itself; corrupted/unknown formats are reported as {@link Outcome#CORRUPT} (Fail-Closed).
 */
public final class PasswordHasher {
    private PasswordHasher() {
    }

    public static final String PREFIX = "$unilogin$bcrypt-sha256$";
    public static final int STORED_LENGTH = 80;
    public static final int DEFAULT_COST = 12;
    public static final int MIN_COST = 10;
    public static final int MAX_COST = 14;
    public static final int SALT_BYTES = 16;
    public static final int BODY_LENGTH = 53;
    private static final String BCRYPT_ALPHABET = "./ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

    public enum Outcome {
        OK, MISMATCH, CORRUPT
    }

    public static final class VerifyResult {
        private final Outcome outcome;
        private final int storedCost;

        public VerifyResult(Outcome outcome, int storedCost) {
            this.outcome = outcome;
            this.storedCost = storedCost;
        }

        public Outcome outcome() { return outcome; }
        public int storedCost() { return storedCost; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof VerifyResult)) return false;
            VerifyResult v = (VerifyResult) o;
            return storedCost == v.storedCost && outcome == v.outcome;
        }

        @Override
        public int hashCode() {
            return 31 * (outcome == null ? 0 : outcome.hashCode()) + storedCost;
        }

        @Override
        public String toString() {
            return "VerifyResult{outcome=" + outcome + ", storedCost=" + storedCost + "}";
        }
    }

    /** Base64(SHA-256(password UTF-8)) as 44 ASCII bytes. Caller should zero the returned array. */
    public static byte[] prehashBytes(String password) {
        byte[] utf8 = password.getBytes(StandardCharsets.UTF_8);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(utf8);
            return Base64.getEncoder().encodeToString(digest).getBytes(StandardCharsets.US_ASCII);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        } finally {
            Arrays.fill(utf8, (byte) 0);
        }
    }

    /** The 44-character pre-hash (Base64 of SHA-256); convenience for known-answer tests. */
    public static String prehashBase64(String password) {
        byte[] bytes = prehashBytes(password);
        try {
            return new String(bytes, StandardCharsets.US_ASCII);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    public static String hash(String password, int cost, SecureRandom random) {
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        return hashWithSalt(password, cost, salt);
    }

    /** Computes the canonical stored hash using a caller-supplied 16-byte salt (tests/KAT). */
    public static String hashWithSalt(String password, int cost, byte[] salt16) {
        if (cost < MIN_COST || cost > MAX_COST) {
            throw new IllegalArgumentException("bcrypt cost out of range");
        }
        if (salt16 == null || salt16.length != SALT_BYTES) {
            throw new IllegalArgumentException("bcrypt salt must be 16 bytes");
        }
        byte[] prehash = prehashBytes(password);
        try {
            // at.favre signature: hash(cost, salt16, passwordBytes)
            byte[] full = BCrypt.with(BCrypt.Version.VERSION_2A).hash(cost, salt16, prehash);
            String encoded = new String(full, StandardCharsets.US_ASCII);
            // encoded = "$2a$12$" + 53 characters
            if (encoded.length() != 60 || !encoded.startsWith("$2a$")) {
                throw new IllegalStateException("unexpected bcrypt output");
            }
            String body = encoded.substring(7);
            String stored = PREFIX + String.format(Locale.ROOT, "%02d", cost) + "$" + body;
            if (stored.length() != STORED_LENGTH) {
                throw new IllegalStateException("unexpected stored hash length");
            }
            return stored;
        } finally {
            Arrays.fill(prehash, (byte) 0);
        }
    }

    /**
     * Verifies a password against a stored hash. Never throws on malformed stored data; returns
     * {@link Outcome#CORRUPT} so callers can fail closed and log an error.
     */
    public static VerifyResult verify(String password, String stored) {
        if (stored == null || stored.length() != STORED_LENGTH || !stored.startsWith(PREFIX)) {
            return new VerifyResult(Outcome.CORRUPT, 0);
        }
        char c0 = stored.charAt(PREFIX.length());
        char c1 = stored.charAt(PREFIX.length() + 1);
        char dollar = stored.charAt(PREFIX.length() + 2);
        if (dollar != '$' || c0 < '0' || c0 > '9' || c1 < '0' || c1 > '9') {
            return new VerifyResult(Outcome.CORRUPT, 0);
        }
        int cost = (c0 - '0') * 10 + (c1 - '0');
        if (cost < MIN_COST || cost > MAX_COST) {
            return new VerifyResult(Outcome.CORRUPT, 0);
        }
        String body = stored.substring(PREFIX.length() + 3);
        if (body.length() != BODY_LENGTH) {
            return new VerifyResult(Outcome.CORRUPT, 0);
        }
        for (int i = 0; i < body.length(); i++) {
            if (BCRYPT_ALPHABET.indexOf(body.charAt(i)) < 0) {
                return new VerifyResult(Outcome.CORRUPT, 0);
            }
        }
        byte[] bcryptInput = prehashBytes(password);
        try {
            byte[] hashBytes = ("$2a$" + c0 + c1 + "$" + body).getBytes(StandardCharsets.US_ASCII);
            BCrypt.Result result = BCrypt.verifyer(BCrypt.Version.VERSION_2A).verify(bcryptInput, hashBytes);
            if (!result.validFormat) {
                return new VerifyResult(Outcome.CORRUPT, cost);
            }
            return new VerifyResult(result.verified ? Outcome.OK : Outcome.MISMATCH, cost);
        } catch (RuntimeException e) {
            return new VerifyResult(Outcome.CORRUPT, cost);
        } finally {
            Arrays.fill(bcryptInput, (byte) 0);
        }
    }

    /** Structural validation of a stored hash string (no password needed). */
    public static boolean isWellFormed(String stored) {
        if (stored == null || stored.length() != STORED_LENGTH || !stored.startsWith(PREFIX)) {
            return false;
        }
        char c0 = stored.charAt(PREFIX.length());
        char c1 = stored.charAt(PREFIX.length() + 1);
        if (stored.charAt(PREFIX.length() + 2) != '$' || c0 < '0' || c0 > '9' || c1 < '0' || c1 > '9') {
            return false;
        }
        int cost = (c0 - '0') * 10 + (c1 - '0');
        if (cost < MIN_COST || cost > MAX_COST) {
            return false;
        }
        String body = stored.substring(PREFIX.length() + 3);
        if (body.length() != BODY_LENGTH) {
            return false;
        }
        for (int i = 0; i < body.length(); i++) {
            if (BCRYPT_ALPHABET.indexOf(body.charAt(i)) < 0) {
                return false;
            }
        }
        return true;
    }
}
