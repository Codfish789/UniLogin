package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.protocol.ResultCode;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Password policy tests (RUNTIME.md section 2.4 / PROTOCOL.md section 8.1). */
public class PasswordPolicyTest {

    private final PasswordPolicy policy = PasswordPolicy.defaults();

    @Test
    public void defaultBounds() {
        assertEquals(6, policy.getMinLength());
        assertEquals(64, policy.getMaxLength());
        assertEquals(PasswordPolicy.DEFAULT_REGEX, policy.getRegex());
    }

    @Test
    public void acceptsStrongPasswords() {
        assertEquals(ResultCode.OK, policy.checkNewPassword("Abc124".toCharArray(), "newname"));
        assertEquals(ResultCode.OK, policy.checkNewPassword("TestPass_123!@#".toCharArray(), "TargetUser"));
        assertEquals(ResultCode.OK, policy.checkNewPassword("aB3_.-!@#%^&*+=?".toCharArray(), "x"));
        assertEquals(ResultCode.OK, policy.checkNewPassword(repeat('a', 64).toCharArray(), "x"));
    }

    @Test
    public void lengthBoundaries() {
        assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, policy.checkNewPassword("a".toCharArray(), "x"));
        assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, policy.checkNewPassword("12345".toCharArray(), "x"));
        assertEquals(ResultCode.OK, policy.checkNewPassword("139257".toCharArray(), "x"));
        assertEquals(ResultCode.OK, policy.checkNewPassword(repeat('x', 64).toCharArray(), "x"));
        assertEquals(ResultCode.ERR_PASSWORD_TOO_LONG, policy.checkNewPassword(repeat('x', 65).toCharArray(), "x"));
        // No trim: spaces are never stripped, so a space-padded password is rejected for
        // charset (it is never silently accepted as "abcdef").
        assertEquals(ResultCode.ERR_PASSWORD_CHARSET, policy.checkNewPassword(" abcdef ".toCharArray(), "x"));
        assertEquals(ResultCode.ERR_PASSWORD_CHARSET, policy.checkNewPassword(" abcd ".toCharArray(), "x"));
    }

    @Test
    public void rejectsEveryDangerousCharacter() {
        String[] bad = {
                "\"", "'", "`", "\\", "/", " ", "\t", "\n", "\r", "\u0000", "\u001f", "\u007f",
                "\u00a7", "(", ")", "[", "]", "{", "}", "<", ">", "|", ";", ":", ",", "$", "~",
                "中文", "Ａ", "\u200b", "\ud83d\ude00", "\u00a0"
        };
        for (String ch : bad) {
            char[] pw = ("Abc123" + ch).toCharArray();
            assertEquals("expected charset rejection for " + escape(ch), ResultCode.ERR_PASSWORD_CHARSET,
                    policy.checkNewPassword(pw, "someuser"));
        }
        for (char c = 0; c < 0x80; c++) {
            if (PasswordPolicy.isSafeChar(c)) {
                continue;
            }
            assertEquals("ASCII " + (int) c, ResultCode.ERR_PASSWORD_CHARSET,
                    policy.checkNewPassword(("Abc12" + c).toCharArray(), "someuser"));
        }
    }

    @Test
    public void acceptsAllHardSafeCharacters() {
        // The contract prose says "64" but the normative regex/set defines 62 alphanumerics
        // plus 13 symbols = 75 characters. The regex/set is authoritative (reported as errata).
        assertEquals(75, PasswordPolicy.SAFE_CHARS.length());
        PasswordPolicy wide = new PasswordPolicy(6, 128, PasswordPolicy.DEFAULT_REGEX, true, null);
        assertEquals(ResultCode.OK, wide.checkNewPassword(PasswordPolicy.SAFE_CHARS.toCharArray(), "someuser"));
        for (char c : PasswordPolicy.SAFE_CHARS.toCharArray()) {
            assertTrue(PasswordPolicy.isSafeChar(c));
        }
    }

    @Test
    public void equalsUsernameIsCaseInsensitiveAndNotTrimmed() {
        assertEquals(ResultCode.ERR_PASSWORD_EQUALS_USERNAME,
                policy.checkNewPassword("TargetUser".toCharArray(), "targetuser"));
        assertEquals(ResultCode.ERR_PASSWORD_EQUALS_USERNAME,
                policy.checkNewPassword("targetuser".toCharArray(), "TargetUser"));
        // "TargetUser" is 10 chars > 6: a space variant is a different password (not trimmed),
        // it is merely not equal to the username.
        assertEquals(ResultCode.OK, policy.checkNewPassword("TargetUser_".toCharArray(), "targetuser"));
        assertEquals(ResultCode.ERR_PASSWORD_CHARSET,
                policy.checkNewPassword(" targetuser ".toCharArray(), "targetuser"));
    }

    @Test
    public void weakPasswordBlacklistCaseInsensitive() {
        assertEquals(ResultCode.ERR_PASSWORD_WEAK, policy.checkNewPassword("password".toCharArray(), "alice"));
        assertEquals(ResultCode.ERR_PASSWORD_WEAK, policy.checkNewPassword("PASSWORD".toCharArray(), "alice"));
        assertEquals(ResultCode.ERR_PASSWORD_WEAK, policy.checkNewPassword("123456".toCharArray(), "alice"));
        assertEquals(ResultCode.OK, policy.checkNewPassword("Password!9".toCharArray(), "alice"));
    }

    @Test
    public void loginDoesNotApplyNewPasswordPolicy() {
        // Per lead ruling: no policy at login; only hash verification decides.
        assertEquals(ResultCode.OK, policy.checkLoginPassword("a".toCharArray()));
        assertEquals(ResultCode.OK, policy.checkLoginPassword("password".toCharArray()));
        assertEquals(ResultCode.OK, policy.checkLoginPassword("abc def".toCharArray()));
        assertEquals(ResultCode.OK, policy.checkLoginPassword(new char[0]));
    }

    @Test
    public void configuredPolicyCanOnlyTighten() {
        // M-07: narrowing/tightening subsets of the 75 hard-safe characters are allowed.
        assertTrue(PasswordPolicy.isValidWhitelistRegex("^[a-z]+$"));
        assertTrue(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9_]+$"));
        assertTrue(PasswordPolicy.isValidWhitelistRegex(PasswordPolicy.DEFAULT_REGEX));
        assertTrue(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=?]+$"));
        // Widening beyond hard-safe characters, empty, or invalid patterns MUST be rejected.
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^.+$"));
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9_.\\-!@#%^&*+=?]+$|.*"));
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9 ]+$"));
        assertFalse(PasswordPolicy.isValidWhitelistRegex("(["));
        assertFalse(PasswordPolicy.isValidWhitelistRegex(""));
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^$"));
    }

    @Test
    public void tightenedWhitelistIsEnforced() {
        String regex = "^[A-Za-z0-9_]+$";
        assertTrue(PasswordPolicy.isValidWhitelistRegex(regex));
        PasswordPolicy tightened = new PasswordPolicy(6, 64, regex, true, null);
        assertEquals(ResultCode.OK, tightened.checkNewPassword("Alpha_99".toCharArray(), "alice"));
        assertEquals(ResultCode.ERR_PASSWORD_CHARSET, tightened.checkNewPassword("Alpha!99".toCharArray(), "alice"));

        PasswordPolicy p = new PasswordPolicy(6, 64, PasswordPolicy.DEFAULT_REGEX, true,
                Arrays.asList("weakpass", "bad char", "BAD!!", "123456"));
        assertEquals(ResultCode.ERR_PASSWORD_WEAK, p.checkNewPassword("weakpass".toCharArray(), "alice"));
        // Entries with unsafe characters are dropped from the blacklist.
        assertEquals(ResultCode.ERR_PASSWORD_CHARSET, p.checkNewPassword("bad char".toCharArray(), "alice"));
        assertFalse(p.getWeakPasswords().contains("bad char"));
        assertEquals(3, p.getWeakPasswords().size());
    }

    @Test
    public void inputArrayIsNeverModified() {
        char[] pw = "  Password1  ".toCharArray();
        char[] copy = pw.clone();
        policy.checkNewPassword(pw, "alice");
        assertTrue(Arrays.equals(copy, pw));
    }

    @Test
    public void boundsAreClamped() {
        PasswordPolicy p = new PasswordPolicy(1, 1000, "bad[", true, null);
        assertEquals(6, p.getMinLength());
        assertEquals(64, p.getMaxLength());
        assertEquals(PasswordPolicy.DEFAULT_REGEX, p.getRegex());
        PasswordPolicy p2 = new PasswordPolicy(10, 128, PasswordPolicy.DEFAULT_REGEX, true, null);
        assertEquals(10, p2.getMinLength());
        assertEquals(128, p2.getMaxLength());
    }

    private static String repeat(char c, int n) {
        char[] a = new char[n];
        Arrays.fill(a, c);
        return new String(a);
    }

    private static String escape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            sb.append(String.format("\\u%04x", (int) s.charAt(i)));
        }
        return sb.toString();
    }
}
