package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

import io.github.codfish789.unilogin.core.client.RememberedSecret;

import org.junit.jupiter.api.Test;

/** REMEMBER_PASSWORD_SPEC §2: cross-branch fixed vectors and decode failure rules. */
class RememberedSecretTest {
    @Test
    void fixedVectorsMatchSpecByteForByte() {
        assertEquals("v1:uUakU45SmSCkgF+1+A==", RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!"));
        assertEquals("v1:rBmwgK2H8pxFeBg=", RememberedSecret.encode("local", "Alex", "hunter2"));
        assertEquals("v1:x81T1Mtrw9p98uh3+2755yB0vAsuhUAemGlgSV3BXgo=",
                RememberedSecret.encode("127.0.0.1:25565", "Player123", "correct horse battery staple"));

        assertEquals("P@ssw0rd!", RememberedSecret.decode("play.example.com", "Steve", "v1:uUakU45SmSCkgF+1+A=="));
        assertEquals("hunter2", RememberedSecret.decode("local", "Alex", "v1:rBmwgK2H8pxFeBg="));
        assertEquals("correct horse battery staple", RememberedSecret.decode("127.0.0.1:25565", "Player123",
                "v1:x81T1Mtrw9p98uh3+2755yB0vAsuhUAemGlgSV3BXgo="));
    }

    @Test
    void serverAndUsernameAreCaseInsensitive() {
        String expected = RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!");
        assertEquals(expected, RememberedSecret.encode("PLAY.Example.COM", "steve", "P@ssw0rd!"));
        assertEquals("P@ssw0rd!", RememberedSecret.decode("PLAY.Example.COM", "STEVE", expected));
    }

    @Test
    void decodeRejectsWrongKeysMalformedAndTamperedInput() {
        String encoded = RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!");
        assertNull(RememberedSecret.decode("other.example.com", "Steve", encoded));
        assertNull(RememberedSecret.decode("play.example.com", "Alex", encoded));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", null));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", ""));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v2:" + encoded.substring(3)));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "not-base64!!!"));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v1:"));
        // Tamper with the last base64 character -> checksum mismatch (or malformed base64).
        String tampered = encoded.substring(0, encoded.length() - 2)
                + (encoded.charAt(encoded.length() - 2) == 'A' ? 'B' : 'A') + encoded.charAt(encoded.length() - 1);
        assertNull(RememberedSecret.decode("play.example.com", "Steve", tampered));
        // Valid structure but replaced plaintext byte -> checksum mismatch.
        byte[] raw = Base64.getDecoder().decode(encoded.substring(3));
        raw[0] ^= 0x01;
        assertNull(RememberedSecret.decode("play.example.com", "Steve",
                "v1:" + Base64.getEncoder().encodeToString(raw)));
    }

    @Test
    void encodeRejectsNullAndEmptyInputsAndNeverContainsPlaintext() {
        assertEquals("", RememberedSecret.encode(null, "Steve", "pw"));
        assertEquals("", RememberedSecret.encode("", "Steve", "pw"));
        assertEquals("", RememberedSecret.encode("srv", null, "pw"));
        assertEquals("", RememberedSecret.encode("srv", "", "pw"));
        assertEquals("", RememberedSecret.encode("srv", "Steve", null));
        assertEquals("", RememberedSecret.encode("srv", "Steve", ""));

        for (String password : new String[] { "P@ssw0rd!", "hunter2", "correct horse battery staple" }) {
            String enc = RememberedSecret.encode("play.example.com", "Steve", password);
            assertTrue(enc.startsWith("v1:"));
            assertFalse(enc.contains(password), "encoded record must not contain the plaintext password");
        }
    }

    @Test
    void unicodePasswordRoundTripsAndMalformedUtf8IsRejected() throws Exception {
        String password = "pässwörd-密码-🔐";
        String encoded = RememberedSecret.encode("play.example.com", "Steve", password);
        assertEquals(password, RememberedSecret.decode("play.example.com", "Steve", encoded));

        // Build a structurally valid record whose plaintext is an invalid UTF-8 byte sequence.
        byte[] key = MessageDigest.getInstance("SHA-256")
                .digest("UniLogin.Remember.v1|srv|user".getBytes(StandardCharsets.UTF_8));
        byte[] plain = new byte[] { (byte) 0xFF, (byte) 0xFE };
        byte[] enc = new byte[plain.length];
        for (int i = 0; i < plain.length; i++) {
            enc[i] = (byte) (plain[i] ^ key[i % key.length]);
        }
        byte[] full = new byte[enc.length + 4];
        System.arraycopy(enc, 0, full, 0, enc.length);
        byte[] keyAndPlain = new byte[key.length + plain.length];
        System.arraycopy(key, 0, keyAndPlain, 0, key.length);
        System.arraycopy(plain, 0, keyAndPlain, key.length, plain.length);
        byte[] check = MessageDigest.getInstance("SHA-256").digest(keyAndPlain);
        System.arraycopy(check, 0, full, enc.length, 4);
        String malformed = "v1:" + Base64.getEncoder().encodeToString(full);
        assertNull(RememberedSecret.decode("srv", "user", malformed), "strict UTF-8 decode must reject malformed bytes");
    }
}
