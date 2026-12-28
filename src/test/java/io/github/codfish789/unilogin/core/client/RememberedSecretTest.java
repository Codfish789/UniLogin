package io.github.codfish789.unilogin.core.client;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * REMEMBER_PASSWORD_SPEC §2/§6.1: shared v1 obfuscation vectors (must match every branch), case
 * insensitive key derivation, decode validation and strict UTF-8 handling.
 */
class RememberedSecretTest {
    @Test
    void fixedVectorsMatchAcrossBranches() {
        assertEquals("v1:uUakU45SmSCkgF+1+A==", RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!"));
        assertEquals("v1:rBmwgK2H8pxFeBg=", RememberedSecret.encode("local", "Alex", "hunter2"));
        assertEquals("v1:x81T1Mtrw9p98uh3+2755yB0vAsuhUAemGlgSV3BXgo=",
                RememberedSecret.encode("127.0.0.1:25565", "Player123", "correct horse battery staple"));
    }

    @Test
    void serverAndUsernameAreCaseInsensitive() {
        assertEquals(RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!"),
                RememberedSecret.encode("PLAY.Example.COM", "steve", "P@ssw0rd!"));
        assertEquals("P@ssw0rd!", RememberedSecret.decode("PLAY.Example.COM", "steve",
                RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!")));
    }

    @Test
    void roundTripCoversUnicodeAndLongPasswordsAndNeverContainsPlaintext() {
        String[] passwords = {"hunter2", "P@ssw0rd!", "correct horse battery staple", "密码パスワード비밀번호",
                "a".repeat(128), "sp ace\t?"};
        for (String pw : passwords) {
            String enc = RememberedSecret.encode("mc.example.org:25565", "Player_1", pw);
            assertTrue(enc.startsWith("v1:"), "v1 prefix");
            assertFalse(enc.contains(pw), "encoded value must not contain the plaintext password");
            assertEquals(pw, RememberedSecret.decode("mc.example.org:25565", "Player_1", enc), "round trip");
        }
    }

    @Test
    void decodeRejectsWrongKeysTamperingEmptyAndOtherPrefixes() {
        String enc = RememberedSecret.encode("play.example.com", "Steve", "P@ssw0rd!");
        assertNull(RememberedSecret.decode("other.example.com", "Steve", enc), "wrong server");
        assertNull(RememberedSecret.decode("play.example.com", "Alex", enc), "wrong username");
        char[] c = enc.toCharArray();
        c[c.length - 5] = c[c.length - 5] == 'A' ? 'B' : 'A';
        assertNull(RememberedSecret.decode("play.example.com", "Steve", new String(c)), "tampered payload/checksum");
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v1:"), "empty payload");
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v1:!!!!"), "invalid base64");
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "v2:" + enc.substring(3)), "other prefix");
        assertNull(RememberedSecret.decode("play.example.com", "Steve", "not-encoded"), "no prefix");
        assertNull(RememberedSecret.decode("play.example.com", "Steve", null), "null value");
        assertNull(RememberedSecret.decode(null, "Steve", enc), "null server");
        assertNull(RememberedSecret.decode("play.example.com", null, enc), "null username");
        assertNull(RememberedSecret.decode("play.example.com", "Steve", enc + "AAAA"), "trailing bytes change checksum");
    }

    @Test
    void emptyInputsEncodeToEmptyAndDecodeToNull() {
        assertEquals("", RememberedSecret.encode("play.example.com", "Steve", ""));
        assertEquals("", RememberedSecret.encode("play.example.com", "Steve", null));
        assertEquals("", RememberedSecret.encode("", "Steve", "pw"));
        assertEquals("", RememberedSecret.encode("play.example.com", "", "pw"));
        assertEquals("", RememberedSecret.encode(null, "Steve", "pw"));
        assertEquals("", RememberedSecret.encode("play.example.com", null, "pw"));
        assertNull(RememberedSecret.decode("play.example.com", "Steve", ""));
        assertNull(RememberedSecret.decode("", "Steve", RememberedSecret.encode("play.example.com", "Steve", "pw")));
    }

    @Test
    void malformedUtf8IsRejectedEvenWithValidChecksum() throws Exception {
        String server = "play.example.com";
        String user = "Steve";
        byte[] key = MessageDigest.getInstance("SHA-256")
                .digest(("UniLogin.Remember.v1|" + server + "|" + user).getBytes(StandardCharsets.UTF_8));
        byte[] plain = {(byte) 0xC3, (byte) 0x28}; // invalid UTF-8 sequence
        byte[] enc = new byte[plain.length];
        for (int i = 0; i < plain.length; i++) {
            enc[i] = (byte) (plain[i] ^ key[i % 32]);
        }
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(key);
        md.update(plain);
        byte[] check = md.digest();
        byte[] out = new byte[enc.length + 4];
        System.arraycopy(enc, 0, out, 0, enc.length);
        System.arraycopy(check, 0, out, enc.length, 4);
        String encoded = "v1:" + Base64.getEncoder().encodeToString(out);
        assertNull(RememberedSecret.decode(server, user, encoded), "strict UTF-8 must reject malformed plaintext");
    }
}
