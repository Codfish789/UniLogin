package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RememberedSecretTest {
    @Test
    void fixedVectorsAreStableAcrossAllBranches() {
        assertEquals("v1:uUakU45SmSCkgF+1+A==",
                RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!"));
        assertEquals("v1:rBmwgK2H8pxFeBg=",
                RememberedSecret.encode("local", "Alex", "hunter2"));
        assertEquals("v1:x81T1Mtrw9p98uh3+2755yB0vAsuhUAemGlgSV3BXgo=",
                RememberedSecret.encode("127.0.0.1:25565", "Player123", "correct horse battery staple"));
    }

    @Test
    void roundTripAndCaseInsensitiveBinding() {
        String encoded = RememberedSecret.encode("PLAY.Example.COM", "steve", "P@ssw0rd!");
        assertEquals("v1:uUakU45SmSCkgF+1+A==", encoded);
        assertEquals("P@ssw0rd!", RememberedSecret.decode("play.example.com", "Steve", encoded));
        assertEquals("P@ssw0rd!", RememberedSecret.decode("PLAY.EXAMPLE.COM", "STEVE", encoded));
        assertFalse(encoded.contains("P@ssw0rd!"), "obfuscated string must not contain plaintext");
        String utf8 = RememberedSecret.encode("local", "Alex", "密码🔐Pass");
        assertEquals("密码🔐Pass", RememberedSecret.decode("local", "Alex", utf8));
    }

    @Test
    void wrongBindingTamperEmptyAndBadPrefixReturnNull() {
        String encoded = RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!");
        assertNull(RememberedSecret.decode("other.example.com", "Steve", encoded));
        assertNull(RememberedSecret.decode("play.example.com", "Alex", encoded));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", encoded.substring(0, encoded.length() - 2) + "AA"));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v1:not-base64!"));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", ""));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", null));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v2:uUakU45SmSCkgF+1+A=="));
        assertEquals("", RememberedSecret.encode("", "Steve", "x"));
        assertEquals("", RememberedSecret.encode("local", "", "x"));
        assertEquals("", RememberedSecret.encode("local", "Alex", ""));
        assertTrue(RememberedSecret.encode(null, "Alex", "x").isEmpty());
    }
}
