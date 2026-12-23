package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.crypto.PasswordHasher;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** BCrypt-SHA256 storage format + KAT (RUNTIME §2.4 / SCHEMA §3.6). */
class PasswordHasherTest {
    private static final String KAT_PASSWORD = "TestPass_123!@#";
    private static final String KAT_PREHASH = "k9ELbt+gKAoi12aKP3q+xKB2EKStajFhkSepP29T1I4=";
    private static final String KAT_STORED = "$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.";

    @Test
    void prehashMatchesKatAndIs44AsciiChars() {
        String p = PasswordHasher.prehash(KAT_PASSWORD);
        assertEquals(KAT_PREHASH, p);
        assertEquals(44, p.length());
        assertEquals(44, p.getBytes(java.nio.charset.StandardCharsets.US_ASCII).length);
        assertEquals("k9ELbt+gKAoi12aKP3q+xKB2EKStajFhkSepP29T1I4=", PasswordHasher.prehash(KAT_PASSWORD));
    }

    @Test
    void deterministicSaltReproducesKatStoredString() {
        String stored = PasswordHasher.hashWithSalt22(KAT_PASSWORD, 12, "TU3nRE7lYU3RWUvyKBC0GO");
        assertEquals(KAT_STORED, stored);
        assertEquals(80, stored.length());
        assertEquals(12, PasswordHasher.costOf(stored));
        assertTrue(PasswordHasher.isWellFormed(stored));
    }

    @Test
    void verifiesKatStringAndRejectsWrongPassword() {
        assertTrue(PasswordHasher.verify(KAT_PASSWORD, KAT_STORED));
        assertFalse(PasswordHasher.verify("TestPass_123!@", KAT_STORED));
        assertFalse(PasswordHasher.verify("testpass_123!@#", KAT_STORED));
        assertFalse(PasswordHasher.verify(KAT_PASSWORD + " ", KAT_STORED));
        assertFalse(PasswordHasher.verify(" " + KAT_PASSWORD, KAT_STORED));
        assertFalse(PasswordHasher.verify("", KAT_STORED));
        assertFalse(PasswordHasher.verify("TestPass_123!@#\u0000", KAT_STORED));
    }

    @Test
    void randomSaltHashesVerifyAndUseIndependentSalts() {
        String a = PasswordHasher.hash("Abcdef_123", 10);
        String b = PasswordHasher.hash("Abcdef_123", 10);
        assertNotEquals(a, b, "independent random salts");
        assertTrue(PasswordHasher.verify("Abcdef_123", a));
        assertTrue(PasswordHasher.verify("Abcdef_123", b));
        assertFalse(PasswordHasher.verify("Abcdef_124", a));
        assertEquals(10, PasswordHasher.costOf(a));
        assertTrue(PasswordHasher.isWellFormed(a));
    }

    @Test
    void prehashAvoidsBcrypt72ByteTruncation() {
        String longPw = "A".repeat(100) + "X";
        String longPw2 = "A".repeat(100) + "Y";
        String h = PasswordHasher.hash(longPw, 10);
        assertTrue(PasswordHasher.verify(longPw, h));
        assertFalse(PasswordHasher.verify(longPw2, h), "differences after byte 72 must still matter");
    }

    @Test
    void malformedOrForeignHashesFailClosedWithoutThrowing() {
        String[] bad = {
                "", "plaintext", "$2a$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.",
                KAT_STORED.substring(0, 79), KAT_STORED + "x", KAT_STORED.replace("$12$", "$09$"),
                KAT_STORED.replace("$12$", "$15$"), KAT_STORED.replace("bcrypt-sha256", "bcrypt-sha512"),
                KAT_STORED.replace("$12$", "$1x$"), KAT_STORED.replace('j', '!')
        };
        for (String s : bad) {
            assertFalse(PasswordHasher.isWellFormed(s), "wellformed: " + s);
            assertFalse(PasswordHasher.verify(KAT_PASSWORD, s), "verify: " + s);
            assertEquals(-1, PasswordHasher.costOf(s));
        }
        assertFalse(PasswordHasher.verify(null, KAT_STORED));
        assertFalse(PasswordHasher.verify(KAT_PASSWORD, null));
        assertThrows(IllegalArgumentException.class, () -> PasswordHasher.hash("Abcdef1", 9));
        assertThrows(IllegalArgumentException.class, () -> PasswordHasher.hash("Abcdef1", 15));
    }

    @Test
    void cost14HashVerifies() {
        String h = PasswordHasher.hash("Abcdef_123", 14);
        assertEquals(14, PasswordHasher.costOf(h));
        assertTrue(PasswordHasher.verify("Abcdef_123", h));
        assertFalse(PasswordHasher.verify("Abcdef_1234", h));
    }
}
