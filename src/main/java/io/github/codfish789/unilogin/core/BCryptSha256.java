package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.util.BundledLibs;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;

/**
 * BCrypt-SHA256 password storage (RUNTIME.md section 2.4 / SCHEMA.md section 3.6).
 *
 * <p>Format: {@code $unilogin$bcrypt-sha256$<cost>$<salt22><hash31>} (exactly 80 chars).
 * The BCrypt "password" input is {@code Base64(SHA-256(UTF-8(password)))}: 44 ASCII
 * characters, so the BCrypt 72-byte truncation trap cannot occur. Every hash uses a
 * fresh 16-byte salt from {@code SecureRandom}.</p>
 *
 * <p>Pure Java (jBCrypt 0.4, ISC licence); no JNI, no non-standard JCE policy needed;
 * compatible with Java 8 through 26. The stored string never carries the {@code $2a$}
 * prefix itself: the verifier reconstructs {@code $2a$<cost>$} + the 53-char body,
 * reading the cost from the stored value (never from live configuration).</p>
 */
public final class BCryptSha256 {

    public static final String ALGORITHM_ID = "bcrypt-sha256";
    public static final String PREFIX = "$unilogin$bcrypt-sha256$";
    public static final int STORAGE_LENGTH = 80;
    public static final int MIN_COST = 10;
    public static final int MAX_COST = 14;
    public static final int DEFAULT_COST = 12;
    public static final int SALT_BYTES = 16;
    public static final int SALT_CHARS = 22;
    public static final int HASH_CHARS = 31;

    private static final char[] BCRYPT_ALPHABET =
            "./ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789".toCharArray();

    private static volatile Method bcryptGensalt;
    private static volatile Method bcryptHashpw;

    private static void ensureBcryptMethods() {
        if (bcryptGensalt != null && bcryptHashpw != null) {
            return;
        }
        synchronized (BCryptSha256.class) {
            if (bcryptGensalt != null && bcryptHashpw != null) {
                return;
            }
            try {
                ClassLoader loader = BundledLibs.isolatedClassLoader();
                if (loader == null) {
                    loader = BCryptSha256.class.getClassLoader();
                }
                Class<?> cls = Class.forName("org.mindrot.jbcrypt.BCrypt", true, loader);
                Method gs = cls.getMethod("gensalt", int.class);
                Method hp = cls.getMethod("hashpw", String.class, String.class);
                bcryptGensalt = gs;
                bcryptHashpw = hp;
            } catch (Exception e) {
                throw new IllegalStateException("jBCrypt unavailable", e);
            }
        }
    }

    private static String callGensalt(int cost) {
        ensureBcryptMethods();
        try {
            return (String) bcryptGensalt.invoke(null, Integer.valueOf(cost));
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new IllegalStateException("jBCrypt gensalt failed", cause);
        } catch (Exception e) {
            throw new IllegalStateException("jBCrypt gensalt failed", e);
        }
    }

    private static String callHashpw(String password, String salt) {
        ensureBcryptMethods();
        try {
            return (String) bcryptHashpw.invoke(null, password, salt);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new IllegalStateException("jBCrypt hashpw failed", cause);
        } catch (Exception e) {
            throw new IllegalStateException("jBCrypt hashpw failed", e);
        }
    }

    private BCryptSha256() {
    }

    /** Result of checking a password against a stored hash. */
    public enum State {
        /** Password matches. */
        MATCH,
        /** Password does not match. */
        MISMATCH,
        /** Stored value is malformed / unknown algorithm: caller MUST fail closed and alert. */
        CORRUPT
    }

    public static final class Verification {
        public final State state;
        public final int storedCost;

        Verification(State state, int storedCost) {
            this.state = state;
            this.storedCost = storedCost;
        }

        public boolean isMatch() {
            return state == State.MATCH;
        }

        public boolean isCorrupt() {
            return state == State.CORRUPT;
        }
    }

    /**
     * Compute the 44-char BCrypt input from a password: standard Base64 of SHA-256(UTF-8).
     * The returned array is temporary and should be zeroed by the caller.
     */
    public static byte[] prehashBytes(char[] password) {
        byte[] utf8 = utf8(password);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] raw = digest.digest(utf8);
            try {
                return Base64.getEncoder().encodeToString(raw).getBytes(StandardCharsets.US_ASCII);
            } finally {
                Arrays.fill(raw, (byte) 0);
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        } finally {
            Arrays.fill(utf8, (byte) 0);
        }
    }

    /** Base64(SHA-256(UTF-8(password))) as a String (44 ASCII chars); test/introspection helper. */
    public static String prehash(char[] password) {
        byte[] pre = prehashBytes(password);
        try {
            return new String(pre, StandardCharsets.US_ASCII);
        } finally {
            Arrays.fill(pre, (byte) 0);
        }
    }

    /** Hash a new password with the given BCrypt cost (10..14) and a fresh random salt. */
    public static String hash(char[] password, int cost) {
        if (cost < MIN_COST || cost > MAX_COST) {
            throw new IllegalArgumentException("bcrypt cost out of range: " + cost);
        }
        byte[] pre = prehashBytes(password);
        try {
            String salt = callGensalt(cost);
            return encode(callHashpw(new String(pre, StandardCharsets.US_ASCII), salt));
        } finally {
            Arrays.fill(pre, (byte) 0);
        }
    }

    /**
     * Hash with an explicit 16-byte raw salt. Used by the KAT test (and only there);
     * production code uses {@link #hash(char[], int)} which draws a CSPRNG salt.
     */
    public static String hashWithSalt(char[] password, int cost, byte[] salt16) {
        if (cost < MIN_COST || cost > MAX_COST) {
            throw new IllegalArgumentException("bcrypt cost out of range: " + cost);
        }
        if (salt16 == null || salt16.length != SALT_BYTES) {
            throw new IllegalArgumentException("salt must be 16 bytes");
        }
        byte[] pre = prehashBytes(password);
        try {
            String bcryptSalt = "$2a$" + twoDigit(cost) + "$" + encodeBase64(salt16, SALT_BYTES, SALT_CHARS);
            return encode(callHashpw(new String(pre, StandardCharsets.US_ASCII), bcryptSalt));
        } finally {
            Arrays.fill(pre, (byte) 0);
        }
    }

    /**
     * Verify a password against a stored {@code $unilogin$bcrypt-sha256$...} string.
     * Never throws on corrupt stored data: returns {@link State#CORRUPT} so callers can
     * fail closed with an ERROR log.
     */
    public static Verification verify(char[] password, String stored) {
        if (stored == null || password == null) {
            return new Verification(State.CORRUPT, 0);
        }
        Parsed parsed = parse(stored);
        if (parsed == null) {
            return new Verification(State.CORRUPT, 0);
        }
        byte[] pre = prehashBytes(password);
        try {
            String bcryptSalt = "$2a$" + stored.substring(24, 26) + "$" + parsed.body;
            String recomputed = callHashpw(new String(pre, StandardCharsets.US_ASCII), bcryptSalt);
            // recomputed = "$2a$<cost>$" + <53-char body>
            if (recomputed == null || recomputed.length() != 7 + 53) {
                return new Verification(State.CORRUPT, parsed.cost);
            }
            String expected = PREFIX + stored.substring(24, 26) + "$" + recomputed.substring(7);
            boolean match = MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.US_ASCII),
                    stored.getBytes(StandardCharsets.US_ASCII));
            if (match) {
                return new Verification(State.MATCH, parsed.cost);
            }
            // A structurally valid stored string that does not reproduce with $2a$ is corrupt,
            // not merely a wrong password: $2b$/$2y$ strings are rejected by parse().
            return new Verification(State.MISMATCH, parsed.cost);
        } catch (RuntimeException e) {
            return new Verification(State.CORRUPT, parsed.cost);
        } finally {
            Arrays.fill(pre, (byte) 0);
        }
    }

    /**
     * Structural and semantic validation of a stored hash. Returns parsed cost/body or
     * {@code null} when the string is corrupt/unknown.
     */
    public static Parsed parse(String stored) {
        if (stored == null || stored.length() != STORAGE_LENGTH || !stored.startsWith(PREFIX)) {
            return null;
        }
        char c0 = stored.charAt(24);
        char c1 = stored.charAt(25);
        if (c0 < '0' || c0 > '9' || c1 < '0' || c1 > '9' || stored.charAt(26) != '$') {
            return null;
        }
        int cost = (c0 - '0') * 10 + (c1 - '0');
        if (cost < MIN_COST || cost > MAX_COST) {
            return null;
        }
        String body = stored.substring(27);
        if (body.length() != SALT_CHARS + HASH_CHARS) {
            return null;
        }
        for (int i = 0; i < body.length(); i++) {
            if (!isBcryptChar(body.charAt(i))) {
                return null;
            }
        }
        return new Parsed(cost, body);
    }

    /** Parse result of a structurally valid stored hash (never contains plaintext). */
    public static final class Parsed {
        public final int cost;
        /** 53 chars: salt22 + hash31. */
        public final String body;

        Parsed(int cost, String body) {
            this.cost = cost;
            this.body = body;
        }
    }

    public static boolean isBcryptChar(char c) {
        return (c >= '.' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static String encode(String bcryptOutput) {
        // bcryptOutput = "$2a$<cost>$" + 53 chars; storage drops the 7-char prefix.
        if (bcryptOutput == null || bcryptOutput.length() != 7 + SALT_CHARS + HASH_CHARS
                || !bcryptOutput.startsWith("$2a$")) {
            throw new IllegalStateException("unexpected BCrypt output");
        }
        String body = bcryptOutput.substring(7);
        String stored = PREFIX + bcryptOutput.substring(4, 6) + "$" + body;
        if (stored.length() != STORAGE_LENGTH || parse(stored) == null) {
            throw new IllegalStateException("unexpected BCrypt output format");
        }
        return stored;
    }

    private static String twoDigit(int cost) {
        return cost < 10 ? "0" + cost : Integer.toString(cost);
    }

    private static byte[] utf8(char[] password) {
        CharsetEncoder encoder = StandardCharsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            ByteBuffer buffer = encoder.encode(CharBuffer.wrap(password));
            byte[] out = new byte[buffer.remaining()];
            buffer.get(out);
            if (buffer.hasArray()) {
                Arrays.fill(buffer.array(), (byte) 0);
            }
            return out;
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("password contains unpaired surrogate");
        }
    }

    /**
     * BCrypt base64 encoding (alphabet {@code ./A-Za-z0-9}); for 16 bytes yields 22 chars.
     * Mirrors the salt encoding used by bcrypt implementations.
     */
    static String encodeBase64(byte[] data, int len, int expectedChars) {
        char[] out = new char[((len * 8 + 5) / 6)];
        int off = 0;
        int olen = 0;
        while (off < len) {
            int c1 = data[off++] & 0xff;
            out[olen++] = BCRYPT_ALPHABET[(c1 >> 2) & 0x3f];
            c1 = (c1 & 0x03) << 4;
            if (off >= len) {
                out[olen++] = BCRYPT_ALPHABET[c1 & 0x3f];
                break;
            }
            int c2 = data[off++] & 0xff;
            c1 |= (c2 >> 4) & 0x0f;
            out[olen++] = BCRYPT_ALPHABET[c1 & 0x3f];
            c1 = (c2 & 0x0f) << 2;
            if (off >= len) {
                out[olen++] = BCRYPT_ALPHABET[c1 & 0x3f];
                break;
            }
            int c3 = data[off++] & 0xff;
            c1 |= (c3 >> 6) & 0x03;
            out[olen++] = BCRYPT_ALPHABET[c1 & 0x3f];
            out[olen++] = BCRYPT_ALPHABET[c3 & 0x3f];
        }
        if (olen != expectedChars) {
            throw new IllegalStateException("bcrypt base64 length " + olen + " != " + expectedChars);
        }
        return new String(out);
    }
}
