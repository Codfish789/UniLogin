package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * REMEMBER_PASSWORD_SPEC §2/§6.1: v1 obfuscation vectors, case-insensitive key derivation,
 * tamper/check rejection, strict UTF-8, empty/non-v1 input and no plaintext leakage.
 */
class RememberedSecretTest {
    @Test
    void fixedVectorsMatchTheCrossBranchContract() {
        assertEquals("v1:uUakU45SmSCkgF+1+A==",
                RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!"));
        assertEquals("v1:rBmwgK2H8pxFeBg=",
                RememberedSecret.encode("local", "Alex", "hunter2"));
        assertEquals("v1:x81T1Mtrw9p98uh3+2755yB0vAsuhUAemGlgSV3BXgo=",
                RememberedSecret.encode("127.0.0.1:25565", "Player123", "correct horse battery staple"));
    }

    @Test
    void serverAndUsernameAreCaseInsensitive() {
        String lower = RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!");
        assertEquals(lower, RememberedSecret.encode("PLAY.Example.COM", "steve", "P@ssw0rd!"));
        assertEquals(lower, RememberedSecret.encode("Play.Example.Com", "STEVE", "P@ssw0rd!"));
        assertEquals("P@ssw0rd!", RememberedSecret.decode("PLAY.Example.COM", "steve", lower));
        assertEquals("P@ssw0rd!", RememberedSecret.decode("play.example.com", "Steve", lower));
    }

    @Test
    void roundTripPreservesUnicodeAndLongPasswords() {
        StringBuilder longTail = new StringBuilder();
        for (int i = 0; i < 120; i++) {
            longTail.append('x');
        }
        String pw = "pässwörd—密码🔐-" + longTail;
        String enc = RememberedSecret.encode("MC.Example.Net:25565", "玩家One", pw);
        assertTrue(enc.startsWith("v1:"));
        assertEquals(pw, RememberedSecret.decode("mc.example.net:25565", "玩家one", enc));
        String enc2 = RememberedSecret.encode("local", "Alex", "correct horse battery staple");
        assertEquals("correct horse battery staple", RememberedSecret.decode("local", "Alex", enc2));
    }

    @Test
    void wrongServerOrUsernameReturnsNull() {
        String enc = RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!");
        assertNull(RememberedSecret.decode("other.example.com", "Steve", enc));
        assertNull(RememberedSecret.decode("play.example.com", "Alex", enc));
        assertNull(RememberedSecret.decode("play.example.com:25565", "Steve", enc));
    }

    @Test
    void tamperedPayloadOrCheckReturnsNull() {
        String enc = RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!");
        char[] chars = enc.toCharArray();
        chars[chars.length - 2] = chars[chars.length - 2] == 'A' ? 'B' : 'A';
        assertNull(RememberedSecret.decode("play.example.com", "Steve", new String(chars)), "tampered check");
        char[] chars2 = enc.toCharArray();
        chars2[4] = chars2[4] == 'u' ? 'v' : 'u';
        assertNull(RememberedSecret.decode("play.example.com", "Steve", new String(chars2)), "tampered ciphertext");
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v1:AAAA"), "too short");
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v1:!!!!"), "bad base64");
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v1:"), "empty payload");
    }

    @Test
    void emptyOrNonV1InputsAreRejectedWithoutThrowing() {
        assertEquals("", RememberedSecret.encode(null, "Steve", "pw"));
        assertEquals("", RememberedSecret.encode("", "Steve", "pw"));
        assertEquals("", RememberedSecret.encode("s", null, "pw"));
        assertEquals("", RememberedSecret.encode("s", "", "pw"));
        assertEquals("", RememberedSecret.encode("s", "u", null));
        assertEquals("", RememberedSecret.encode("s", "u", ""));
        assertNull(RememberedSecret.decode("s", "u", null));
        assertNull(RememberedSecret.decode("s", "u", ""));
        assertNull(RememberedSecret.decode("s", "u", "v2:AAAA"));
        assertNull(RememberedSecret.decode("s", "u", "plain-text-password"));
        assertNull(RememberedSecret.decode(null, "u", "v1:AAAA"));
        assertNull(RememberedSecret.decode("s", "", "v1:AAAA"));
    }

    @Test
    void encodedValueNeverContainsThePlaintextPassword() {
        String enc = RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!");
        assertFalse(enc.contains("P@ssw0rd!"));
        assertFalse(enc.toLowerCase().contains("p@ssw0rd"));
        String enc2 = RememberedSecret.encode("local", "Alex", "correct horse battery staple");
        assertFalse(enc2.contains("correct horse battery staple"));
        assertTrue(enc2.matches("v1:[A-Za-z0-9+/=]+"), "standard Base64 v1 payload: " + enc2);
    }
}
