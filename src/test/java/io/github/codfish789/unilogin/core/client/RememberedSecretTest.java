package io.github.codfish789.unilogin.core.client;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Cross-branch fixed vectors and failure modes for the client-only remember-password codec. */
public class RememberedSecretTest {

    @Test
    public void fixedVectorsMatchAcrossAllBranches() {
        assertEquals("v1:uUakU45SmSCkgF+1+A==",
                RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!"));
        assertEquals("v1:rBmwgK2H8pxFeBg=",
                RememberedSecret.encode("local", "Alex", "hunter2"));
        assertEquals("v1:x81T1Mtrw9p98uh3+2755yB0vAsuhUAemGlgSV3BXgo=",
                RememberedSecret.encode("127.0.0.1:25565", "Player123", "correct horse battery staple"));
        // Server + username are case-insensitive for key derivation.
        assertEquals("v1:uUakU45SmSCkgF+1+A==",
                RememberedSecret.encode("PLAY.Example.COM", "steve", "P@ssw0rd!"));
    }

    @Test
    public void decodeRoundTripsAndRejectsWrongContextOrTampering() {
        String enc = RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!");
        assertEquals("P@ssw0rd!", RememberedSecret.decode("play.example.com", "Steve", enc));
        assertEquals("P@ssw0rd!", RememberedSecret.decode("PLAY.EXAMPLE.COM", "steve", enc));
        assertNull("wrong server", RememberedSecret.decode("other.example.com", "Steve", enc));
        assertNull("wrong username", RememberedSecret.decode("play.example.com", "Alex", enc));

        // Any single-byte tamper must fail the 4-byte check tag.
        byte[] raw = Base64.getDecoder().decode(enc.substring(3));
        for (int i = 0; i < raw.length; i++) {
            raw[i] ^= 0x01;
            String bad = "v1:" + Base64.getEncoder().encodeToString(raw);
            assertNull("tampered byte " + i, RememberedSecret.decode("play.example.com", "Steve", bad));
            raw[i] ^= 0x01;
        }
        assertNull("bad base64", RememberedSecret.decode("play.example.com", "Steve", "v1:!!!notbase64"));
        assertNull("too short", RememberedSecret.decode("play.example.com", "Steve", "v1:AAAA"));
        assertNull("wrong prefix", RememberedSecret.decode("play.example.com", "Steve", "v2:AAAA"));
        assertNull("null encoded", RememberedSecret.decode("play.example.com", "Steve", null));
        assertNull("empty encoded", RememberedSecret.decode("play.example.com", "Steve", ""));
        assertNull("null server", RememberedSecret.decode(null, "Steve", enc));
        assertNull("empty username", RememberedSecret.decode("play.example.com", "", enc));
    }

    @Test
    public void encodeRejectsEmptyInputsAndNeverContainsPlaintext() {
        assertEquals("", RememberedSecret.encode("s", "u", ""));
        assertEquals("", RememberedSecret.encode("s", "u", null));
        assertEquals("", RememberedSecret.encode("", "u", "pw"));
        assertEquals("", RememberedSecret.encode(null, "u", "pw"));
        assertEquals("", RememberedSecret.encode("s", "", "pw"));
        assertEquals("", RememberedSecret.encode("s", null, "pw"));
        String password = "correct horse battery staple";
        String enc = RememberedSecret.encode("127.0.0.1:25565", "Player123", password);
        assertFalse("encoded value must not contain plaintext", enc.contains(password));
        assertFalse("encoded value must not contain raw UTF-8 bytes", new String(enc.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1)
                .contains(password));
        assertTrue(enc.startsWith("v1:"));
        assertTrue("stored record is not the plaintext password", !enc.equals(password));
    }
}
