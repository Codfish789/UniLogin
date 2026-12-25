package io.github.codfish789.unilogin.core;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * BCrypt-SHA256 known-answer tests. The storage string below is the contract KAT
 * (RUNTIME.md section 2.4 / SCHEMA.md section 3.6) and was cross-verified with jBCrypt 0.4.
 */
public class BCryptSha256Test {

    private static final String PASSWORD = "TestPass_123!@#";
    private static final String PREHASH = "k9ELbt+gKAoi12aKP3q+xKB2EKStajFhkSepP29T1I4=";
    private static final byte[] SALT16 = hex("556e694c6f67696e53616c7430313621");
    private static final String SALT22 = "TU3nRE7lYU3RWUvyKBC0GO";
    private static final String STORED =
            "$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.";

    @Test
    public void prehashKat() {
        assertEquals(PREHASH, BCryptSha256.prehash(PASSWORD.toCharArray()));
        byte[] pre = BCryptSha256.prehashBytes(PASSWORD.toCharArray());
        assertEquals(44, pre.length);
        assertEquals(PREHASH, new String(pre, StandardCharsets.US_ASCII));
    }

    @Test
    public void bcryptSaltEncodingKat() {
        assertEquals(SALT22, BCryptSha256.encodeBase64(SALT16, 16, 22));
    }

    @Test
    public void hashWithFixedSaltMatchesContractKat() {
        String stored = BCryptSha256.hashWithSalt(PASSWORD.toCharArray(), 12, SALT16);
        assertEquals(STORED, stored);
        assertEquals(80, stored.length());
    }

    @Test
    public void verifiesContractKat() {
        BCryptSha256.Verification v = BCryptSha256.verify(PASSWORD.toCharArray(), STORED);
        assertEquals(BCryptSha256.State.MATCH, v.state);
        assertEquals(12, v.storedCost);
        assertTrue(v.isMatch());
        assertFalse(v.isCorrupt());
    }

    @Test
    public void rejectsWrongPassword() {
        assertEquals(BCryptSha256.State.MISMATCH, BCryptSha256.verify("TestPass_123!@".toCharArray(), STORED).state);
        assertEquals(BCryptSha256.State.MISMATCH, BCryptSha256.verify("testpass_123!@#".toCharArray(), STORED).state);
        // not trimmed
        assertEquals(BCryptSha256.State.MISMATCH, BCryptSha256.verify(" TestPass_123!@#".toCharArray(), STORED).state);
        assertEquals(BCryptSha256.State.MISMATCH, BCryptSha256.verify("TestPass_123!@# ".toCharArray(), STORED).state);
        assertEquals(BCryptSha256.State.MISMATCH, BCryptSha256.verify(new char[0], STORED).state);
    }

    @Test
    public void corruptOrUnknownStorageFailsClosed() {
        assertNull(BCryptSha256.parse(STORED.replace("$unilogin$bcrypt-sha256$", "$2a$")));
        assertNull(BCryptSha256.parse(STORED.replace("$unilogin$bcrypt-sha256$12$", "$unilogin$bcrypt-sha256$09$")));
        assertNull(BCryptSha256.parse(STORED.replace("$unilogin$bcrypt-sha256$12$", "$unilogin$bcrypt-sha256$15$")));
        assertNull(BCryptSha256.parse(STORED.substring(0, 79)));
        assertNull(BCryptSha256.parse(STORED + "x"));
        assertNull(BCryptSha256.parse(STORED.replace("TU3n", "TU3!")));
        assertNull(BCryptSha256.parse(STORED.replace("$12$", "$1x$")));
        assertNull(BCryptSha256.parse(null));
        assertNull(BCryptSha256.parse("$2a$12$abcdefghijklmnopqrstuvABCDEFGHIJKLMNOPQRSTUVWXYZ01234"));
        assertEquals(BCryptSha256.State.CORRUPT,
                BCryptSha256.verify(PASSWORD.toCharArray(), STORED.replace("$12$", "$09$")).state);
        assertEquals(BCryptSha256.State.CORRUPT,
                BCryptSha256.verify(PASSWORD.toCharArray(), "$2a$12$" + STORED.substring(30)).state);
        assertEquals(BCryptSha256.State.CORRUPT,
                BCryptSha256.verify(PASSWORD.toCharArray(), "plaintext-password").state);
        // $2b$ / $2y$ prefix storage is not this algorithm: must be rejected, not guessed.
        assertEquals(BCryptSha256.State.CORRUPT,
                BCryptSha256.verify(PASSWORD.toCharArray(), STORED.replace("$unilogin$bcrypt-sha256$", "$2b$bcrypt-sha256$")).state);
    }

    @Test
    public void freshHashesUseIndependentSaltsAndVerify() {
        char[] pw = "CorrectHorse_99".toCharArray();
        String a = BCryptSha256.hash(pw, 10);
        String b = BCryptSha256.hash(pw, 10);
        assertEquals(80, a.length());
        assertEquals(80, b.length());
        assertTrue(a.startsWith("$unilogin$bcrypt-sha256$10$"));
        assertFalse("fresh salt must differ", a.equals(b));
        assertNotNull(BCryptSha256.parse(a));
        assertEquals(BCryptSha256.State.MATCH, BCryptSha256.verify(pw, a).state);
        assertEquals(BCryptSha256.State.MATCH, BCryptSha256.verify(pw, b).state);
        assertEquals(10, BCryptSha256.verify(pw, a).storedCost);
    }

    @Test
    public void prehashEliminates72ByteTruncation() {
        // Two passwords sharing the first 72 bytes but differing afterwards must not collide.
        char[] prefix = new char[72];
        java.util.Arrays.fill(prefix, 'a');
        char[] p1 = (new String(prefix) + "X").toCharArray();
        char[] p2 = (new String(prefix) + "Y").toCharArray();
        assertFalse(BCryptSha256.prehash(p1).equals(BCryptSha256.prehash(p2)));
        String h = BCryptSha256.hash(p1, 10);
        assertEquals(BCryptSha256.State.MISMATCH, BCryptSha256.verify(p2, h).state);
        assertEquals(BCryptSha256.State.MATCH, BCryptSha256.verify(p1, h).state);
    }

    @Test
    public void costRangeIsEnforced() {
        try {
            BCryptSha256.hash("Abc123".toCharArray(), 9);
            org.junit.Assert.fail("cost below 10 accepted");
        } catch (IllegalArgumentException expected) {
            // ok
        }
        try {
            BCryptSha256.hash("Abc123".toCharArray(), 15);
            org.junit.Assert.fail("cost above 14 accepted");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
