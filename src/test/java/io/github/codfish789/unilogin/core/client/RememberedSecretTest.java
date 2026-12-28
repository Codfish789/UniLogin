package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** RememberedSecret v1 fixed vectors, case-insensitive keying, tamper detection and strict UTF-8. */
class RememberedSecretTest {
    @Test
    void fixedVectorsMatchAcrossAllBranches() {
        assertEquals("v1:uUakU45SmSCkgF+1+A==",
                RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!"));
        assertEquals("v1:rBmwgK2H8pxFeBg=",
                RememberedSecret.encode("local", "Alex", "hunter2"));
        assertEquals("v1:x81T1Mtrw9p98uh3+2755yB0vAsuhUAemGlgSV3BXgo=",
                RememberedSecret.encode("127.0.0.1:25565", "Player123", "correct horse battery staple"));
    }

    @Test
    void serverAndUsernameAreCaseInsensitiveAndRoundTrip() {
        String encoded = RememberedSecret.encode("PLAY.Example.COM", "steve", "P@ssw0rd!");
        assertEquals("v1:uUakU45SmSCkgF+1+A==", encoded);
        assertEquals("P@ssw0rd!", RememberedSecret.decode("play.example.com", "Steve", encoded));
        assertEquals("P@ssw0rd!", RememberedSecret.decode("PLAY.example.com", "STEVE", encoded));
        assertEquals("hunter2", RememberedSecret.decode("LOCAL", "alex",
                RememberedSecret.encode("local", "Alex", "hunter2")));
        String unicode = "pässwörd-密码-🔐";
        assertEquals(unicode, RememberedSecret.decode("server", "user",
                RememberedSecret.encode("SERVER", "USER", unicode)));
    }

    @Test
    void mismatchedKeysTamperLegacyAndEmptyInputsReturnNull() {
        String encoded = RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!");
        assertNull(RememberedSecret.decode("other.example.com", "Steve", encoded));
        assertNull(RememberedSecret.decode("play.example.com", "Alex", encoded));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", null));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", ""));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "plain-text"));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v2:" + encoded.substring(3)));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v1:not-base64!!"));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v1:AAAA"));

        byte[] raw = java.util.Base64.getDecoder().decode(encoded.substring(3));
        byte[] tampered = raw.clone();
        tampered[0] ^= 0x01;
        assertNull(RememberedSecret.decode("play.example.com", "Steve",
                "v1:" + java.util.Base64.getEncoder().encodeToString(tampered)));
        byte[] shortCheck = raw.clone();
        shortCheck[shortCheck.length - 1] ^= 0x01;
        assertNull(RememberedSecret.decode("play.example.com", "Steve",
                "v1:" + java.util.Base64.getEncoder().encodeToString(shortCheck)));
    }

    @Test
    void encodedValueNeverContainsPlaintextAndEmptyInputsEncodeEmpty() {
        String password = "P@ssw0rd!";
        String encoded = RememberedSecret.encode("play.example.com", "Steve", password);
        assertFalse(encoded.contains(password), "encoded blob must not contain the plaintext password");
        assertTrue(encoded.startsWith("v1:"));
        assertEquals("", RememberedSecret.encode("", "Steve", password));
        assertEquals("", RememberedSecret.encode("play.example.com", "", password));
        assertEquals("", RememberedSecret.encode("play.example.com", "Steve", ""));
        assertEquals("", RememberedSecret.encode(null, "Steve", password));
        assertEquals("", RememberedSecret.encode("play.example.com", null, password));
        assertEquals("", RememberedSecret.encode("play.example.com", "Steve", null));
    }
}
