package io.github.codfish789.unilogin.core.security;

import io.github.codfish789.unilogin.core.protocol.ResultCode;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SecurityKATTest {

    @Test
    void bcryptSha256KnownAnswerVector() {
        String password = "TestPass_123!@#";
        assertEquals("k9ELbt+gKAoi12aKP3q+xKB2EKStajFhkSepP29T1I4=", PasswordHasher.prehashBase64(password));
        byte[] salt = hex("556e694c6f67696e53616c7430313621");
        String stored = PasswordHasher.hashWithSalt(password, 12, salt);
        assertEquals("$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.", stored);
        assertEquals(80, stored.length());
        assertTrue(PasswordHasher.isWellFormed(stored));

        PasswordHasher.VerifyResult ok = PasswordHasher.verify(password, stored);
        assertEquals(PasswordHasher.Outcome.OK, ok.outcome());
        assertEquals(12, ok.storedCost());

        assertEquals(PasswordHasher.Outcome.MISMATCH, PasswordHasher.verify("TestPass_123!@", stored).outcome());
        assertEquals(PasswordHasher.Outcome.MISMATCH, PasswordHasher.verify("testpass_123!@#", stored).outcome());
        assertEquals(PasswordHasher.Outcome.MISMATCH, PasswordHasher.verify("", stored).outcome());
        // no silent trim: a padded password is a different password
        assertEquals(PasswordHasher.Outcome.MISMATCH, PasswordHasher.verify(" TestPass_123!@#", stored).outcome());
        assertEquals(PasswordHasher.Outcome.MISMATCH, PasswordHasher.verify("TestPass_123!@# ", stored).outcome());
    }

    @Test
    void randomSaltHashesAreUniqueAndVerifiable() {
        SecureRandom random = new SecureRandom();
        String h1 = PasswordHasher.hash("CorrectHorse_1", 10, random);
        String h2 = PasswordHasher.hash("CorrectHorse_1", 10, random);
        assertNotEquals(h1, h2, "independent random salt per hash");
        assertTrue(h1.startsWith("$unilogin$bcrypt-sha256$10$"));
        assertEquals(80, h1.length());
        assertTrue(PasswordHasher.isWellFormed(h1));
        assertEquals(PasswordHasher.Outcome.OK, PasswordHasher.verify("CorrectHorse_1", h1).outcome());
        assertEquals(PasswordHasher.Outcome.MISMATCH, PasswordHasher.verify("CorrectHorse_2", h1).outcome());
        // cost is read from the stored string, not from a global setting
        assertEquals(10, PasswordHasher.verify("CorrectHorse_1", h1).storedCost());
    }

    @Test
    void corruptStoredHashesAreRejectedFailClosed() {
        String good = "$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.";
        List<String> bad = new ArrayList<>();
        bad.add(null);
        bad.add("");
        bad.add("plaintextpassword");
        bad.add("$2a$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.");
        bad.add("$unilogin$bcrypt-sha256$09$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.");
        bad.add("$unilogin$bcrypt-sha256$15$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.");
        bad.add("$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz!");
        bad.add(good.substring(0, 79));
        bad.add(good + "x");
        bad.add("$unilogin$bcrypt-sha256$12$" + "!".repeat(53));
        bad.add("$unilogin$md5$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.");
        for (String s : bad) {
            assertEquals(PasswordHasher.Outcome.CORRUPT, PasswordHasher.verify("TestPass_123!@#", s).outcome(), "must be corrupt: " + s);
            assertFalse(PasswordHasher.isWellFormed(s));
        }
    }

    @Test
    void hardWhitelistHas75CharsAndDefaultRegexAccepted() {
        assertEquals(75, PasswordPolicy.HARD_WHITELIST.length());
        assertTrue(PasswordPolicy.isValidWhitelistRegex(PasswordPolicy.DEFAULT_REGEX));
        assertTrue(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=?]{1,64}$"));
        // M-07: tightening/narrowing subsets of the 75-char hard set are accepted
        assertTrue(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9]+$"), "subset tightening of hard whitelist allowed");
        assertTrue(PasswordPolicy.isValidWhitelistRegex("^[a-z0-9_]{6,32}$"), "narrowed length/charset subset allowed");
        // loosening / empty intersection / ReDoS rejected
        assertFalse(PasswordPolicy.isValidWhitelistRegex(".*"));
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=? ]+$"), "space must not be allowed");
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=?]+$|.*"), "loosening via alternation rejected");
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^[ ]+$"), "disjoint from hard set rejected");
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^[\\u4e00-\\u9fff]+$"), "non-ASCII empty intersection rejected");
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^(a+)+$"), "nested quantifier ReDoS rejected");
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^(a|aa)+$"), "quantified alternation ReDoS rejected");
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^([a-z])\\1+$"), "backreference rejected");
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^(?=a)[a-z]+$"), "lookaround rejected");
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^[a-z]{1,200}$"), "excessive bounded repetition rejected");
        assertFalse(PasswordPolicy.isValidWhitelistRegex("["));
        assertFalse(PasswordPolicy.isValidWhitelistRegex(""));
        assertFalse(PasswordPolicy.isValidWhitelistRegex("a".repeat(257)));
    }

    @Test
    void passwordPolicyOrderAndBoundaries() {
        PasswordPolicy.Rules r = PasswordPolicy.Rules.defaults();
        assertNull(PasswordPolicy.validateNewPassword("Abc123_!", "Steve", r));
        assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, PasswordPolicy.validateNewPassword("Abc12", "Steve", r));
        assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, PasswordPolicy.validateNewPassword("", "Steve", r));
        assertEquals(ResultCode.ERR_PASSWORD_TOO_LONG, PasswordPolicy.validateNewPassword("a".repeat(65), "Steve", r));
        assertNull(PasswordPolicy.validateNewPassword("a".repeat(64), "Steve", r));
        // 128 max accepted when configured
        PasswordPolicy.Rules wide = new PasswordPolicy.Rules(6, 128, PasswordPolicy.DEFAULT_REGEX, true, PasswordPolicy.DEFAULT_WEAK_PASSWORDS);
        assertNull(PasswordPolicy.validateNewPassword("a1".repeat(60), "Steve", wide));
        assertEquals(ResultCode.ERR_PASSWORD_TOO_LONG, PasswordPolicy.validateNewPassword("a1".repeat(64) + "x", "Steve", wide));

        // forbidden characters (always rejected, never trimmed or normalised)
        String[] badChars = {"abc 123", "abc'123", "abc\"123", "abc`123", "abc\\123", "abc/123", "abc§123",
                "abc(123", "abc)123", "abc[123", "abc]123", "abc{123", "abc}123", "abc<123", "abc>123",
                "abc|123", "abc;123", "abc:123", "abc,123", "abc$123", "abc~123", "abc\t123", "abc\n123",
                "abc\u0000123", "abc\u007f123", "abc\u00a0123", "abc密码123", "abc😀123", "abc\u200b123",
                "abc\u3000123", "abc\u4e2d123", " abcdef", "abcdef ", "Abc123_!\n"};
        for (String pw : badChars) {
            ResultCode rc = PasswordPolicy.validateNewPassword(pw, "Steve", r);
            assertEquals(ResultCode.ERR_PASSWORD_CHARSET, rc, "expected charset rejection for: " + pw.replace("\n", "\\n"));
        }
        // length is checked before charset
        assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, PasswordPolicy.validateNewPassword("a b", "Steve", r));
        assertEquals(ResultCode.ERR_PASSWORD_TOO_LONG, PasswordPolicy.validateNewPassword("a".repeat(60) + " " + "b".repeat(10), "Steve", r));

        // equals username (case-insensitive), after charset
        assertEquals(ResultCode.ERR_PASSWORD_EQUALS_USERNAME, PasswordPolicy.validateNewPassword("Steve_123", "Steve_123", r));
        assertEquals(ResultCode.ERR_PASSWORD_EQUALS_USERNAME, PasswordPolicy.validateNewPassword("steve_123", "Steve_123", r));
        // weak password blacklist, exact lowercase match
        assertEquals(ResultCode.ERR_PASSWORD_WEAK, PasswordPolicy.validateNewPassword("Password", "Steve", r));
        assertEquals(ResultCode.ERR_PASSWORD_WEAK, PasswordPolicy.validateNewPassword("QWERTY123", "Steve", r));
        // the 75 hard characters pass charset (and don't hit weak/username)
        assertNull(PasswordPolicy.validateNewPassword(PasswordPolicy.HARD_WHITELIST, "Steve", wide));
    }

    @Test
    void weakListEntriesMustRespectWhitelist() {
        PasswordPolicy.Rules r = PasswordPolicy.Rules.defaults();
        assertTrue(PasswordPolicy.isValidWeakEntry("password", r));
        assertFalse(PasswordPolicy.isValidWeakEntry("pass word", r));
        assertFalse(PasswordPolicy.isValidWeakEntry("密码", r));
        assertFalse(PasswordPolicy.isValidWeakEntry("", r));
        assertFalse(PasswordPolicy.isValidWeakEntry("a".repeat(129), r));
    }

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
