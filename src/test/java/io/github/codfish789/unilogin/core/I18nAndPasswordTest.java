package io.github.codfish789.unilogin.core;


import io.github.codfish789.unilogin.testutil.J8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.password.PasswordHasher;
import io.github.codfish789.unilogin.core.password.PasswordPolicy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** i18n completeness, BCrypt-SHA256 KAT and password-policy ordering. */
class I18nAndPasswordTest {
    @TempDir
    Path tmp;

    @Test
    void tenLocalesHaveAll170KeysAndMatchingPlaceholders() {
        I18n i18n = new I18n("en_us", tmp, null);
        Map<String, String> en = i18n.snapshot("en_us");
        assertEquals(170, en.size(), "en_us key count (162 baseline + 4 reminder keys + actionbar + gui.disabled + remember checkbox + gui.error.register_ip_limit)");
        assertNotNull(en.get("unilogin.cmd.gui.disabled"), "forced-CHAT /login gui refusal key");
        assertEquals("[{prefix}]", placeholders(en.get("unilogin.cmd.gui.disabled")),
                "gui.disabled only has {prefix}");
        assertEquals("Save password on trusted devices only", en.get("unilogin.gui.checkbox.rememberPassword"),
                "remember-password checkbox label");
        assertEquals("[]", placeholders(en.get("unilogin.gui.checkbox.rememberPassword")),
                "remember-password label has no placeholders");
        assertEquals(10, I18n.BUILTIN.size());
        for (String loc : I18n.BUILTIN) {
            Map<String, String> m = i18n.snapshot(loc);
            assertEquals(en.keySet(), m.keySet(), loc + " key set must equal en_us");
            for (Map.Entry<String, String> e : en.entrySet()) {
                String v = m.get(e.getKey());
                assertNotNull(v, loc + " missing " + e.getKey());
                assertFalse(v.isEmpty(), loc + " empty " + e.getKey());
                assertEquals(placeholders(e.getValue()), placeholders(v), loc + " placeholders for " + e.getKey());
            }
        }
    }

    /**
     * UX_STANDARD 2026-12-25: the actionbar carries countdown + remaining attempts for every
     * locale; the subtitle is command-only and must no longer carry {seconds}.
     */
    @Test
    void actionbarCarriesCountdownAndAttemptsWhileSubtitleIsCommandOnly() {
        I18n i18n = new I18n("en_us", tmp, null);
        String subR = i18n.text("en_us", "unilogin.reminder.subtitle.register");
        String subL = i18n.text("en_us", "unilogin.reminder.subtitle.login");
        for (String s : new String[]{subR, subL}) {
            assertFalse(s.contains("{seconds}"), "subtitle must not carry the countdown: " + s);
            assertFalse(s.contains("\u00b7"), "subtitle is command-only, no countdown separator: " + s);
        }
        assertEquals("/register <password> <confirm>", I18n.stripFormatting(subR));
        assertEquals("/login <password>", I18n.stripFormatting(subL));

        String bar = i18n.text("en_us", "unilogin.reminder.actionbar", "seconds", 49, "attempts", 2);
        assertEquals("Time left: 49s \u00b7 Attempts left: 2", I18n.stripFormatting(bar));
        assertTrue(bar.contains("&649&r") && bar.contains("&62&r"), "numbers are gold (not bold) with reset: " + bar);
        assertFalse(bar.contains("&l"), "vanilla v2: actionbar must not be bold: " + bar);
        for (String loc : I18n.BUILTIN) {
            String b = i18n.text(loc, "unilogin.reminder.actionbar", "seconds", 7, "attempts", 3);
            assertFalse(b.contains("{seconds}") || b.contains("{attempts}"), loc + " unresolved: " + b);
            String plain = I18n.stripFormatting(b);
            assertTrue(plain.contains("7") && plain.contains("3"), loc + " missing numbers: " + plain);
            assertFalse(i18n.text(loc, "unilogin.reminder.subtitle.register").contains("{seconds}"), loc);
            assertFalse(i18n.text(loc, "unilogin.reminder.subtitle.login").contains("{seconds}"), loc);
            assertFalse(i18n.text(loc, "unilogin.reminder.subtitle.register").contains("&l"), loc + " subtitle must not be bold");
            assertFalse(i18n.text(loc, "unilogin.reminder.subtitle.login").contains("&l"), loc + " subtitle must not be bold");
            assertFalse(i18n.text(loc, "unilogin.reminder.actionbar", "seconds", 7, "attempts", 3).contains("&l"), loc + " actionbar must not be bold");
        }
    }

    /** UX_STANDARD zh-CN wording (2026-12-26): actionbar must say 剩余次数, not 剩余尝试次数. */
    @Test
    void zhCnActionbarUsesRemainingCountWording() {
        I18n i18n = new I18n("en_us", tmp, null);
        String bar = i18n.text("zh_cn", "unilogin.reminder.actionbar", "seconds", 59, "attempts", 3);
        assertEquals("&7\u5269\u4f59\u65f6\u95f4\uff1a&659&r&7 \u79d2 &8\u00b7 &7\u5269\u4f59\u6b21\u6570\uff1a&63&r&7", bar);
        assertEquals("\u5269\u4f59\u65f6\u95f4\uff1a59 \u79d2 \u00b7 \u5269\u4f59\u6b21\u6570\uff1a3", I18n.stripFormatting(bar));
        assertFalse(I18n.stripFormatting(bar).contains("\u5c1d\u8bd5\u6b21\u6570"), "UX_STANDARD zh wording is 剩余次数");
        assertTrue(bar.contains("&659&r") && bar.contains("&63&r"), "gold (not bold) numbers + reset kept");
        assertFalse(bar.contains("&l"), "vanilla v2: zh actionbar must not be bold");
    }

    private static String placeholders(String s) {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{[a-z_]+\\}").matcher(s);
        while (m.find()) {
            out.add(m.group());
        }
        return out.toString();
    }

    @Test
    void localeNormalizationFallbackAndFormatting() {
        I18n i18n = new I18n("en_us", tmp, null);
        assertEquals("zh_cn", I18n.normalize("zh-CN"));
        assertEquals("zh_cn", i18n.resolveLocale("zh-CN"));
        assertEquals("en_us", i18n.resolveLocale("xx_yy"));
        String text = i18n.text("en_us", "unilogin.chat.guide.login", "prefix", "[P] ", "guiButton", "[[B|/login gui]]");
        assertTrue(text.startsWith("[P] "));
        assertTrue(text.contains("[[B|/login gui]]"));
        assertEquals("B", I18n.stripFormatting("[[B|/login gui]]"));
        // Button labels may themselves contain brackets (the shipped [Window login] button).
        assertEquals("[Window login]", I18n.stripFormatting("&b[[[Window login]|/login gui]]&r"));
        String raw = i18n.text("en_us", "unilogin.error.invalid_password");
        assertTrue(raw.length() > 0);
    }

    @Test
    void bcryptSha256KnownAnswerVector() {
        String canonical = "$unilogin$bcrypt-sha256$12$TU3nRE7lYU3RWUvyKBC0GOj9Lyw6Y5FArvr/z1HyscZQpbRtDWyz.";
        byte[] password = "TestPass_123!@#".getBytes(StandardCharsets.UTF_8);
        assertEquals("k9ELbt+gKAoi12aKP3q+xKB2EKStajFhkSepP29T1I4=", PasswordHasher.prehash(password));
        assertEquals(canonical, PasswordHasher.hashWithRawSalt(password, 12,
                io.github.codfish789.unilogin.core.util.Bytes.unhex("556e694c6f67696e53616c7430313621")));
        assertTrue(PasswordHasher.verify(password, canonical));
        assertTrue(PasswordHasher.isValidFormat(canonical));
        assertEquals(12, PasswordHasher.costOf(canonical));
        assertFalse(PasswordHasher.verify("WrongPass_123!".getBytes(StandardCharsets.UTF_8), canonical));
        String random = PasswordHasher.hash(password, 10);
        assertTrue(random.startsWith("$unilogin$bcrypt-sha256$"));
        assertEquals(80, random.length());
        assertFalse(random.equals(PasswordHasher.hash(password, 10)), "each hash uses an independent random salt");
    }

    @Test
    void passwordPolicyChecksInContractOrder() {
        String regex = PasswordPolicy.DEFAULT_REGEX;
        String[] weak = {"123456", "password"};
        java.util.List<String> list = java.util.Arrays.asList(weak);
        assertEquals(4, PasswordPolicy.checkNewPassword("bob", "abc".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(5, PasswordPolicy.checkNewPassword("bob", (J8.repeat("a", 65)).getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(6, PasswordPolicy.checkNewPassword("bob", "abc def".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(6, PasswordPolicy.checkNewPassword("bob", "abc\"def".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(6, PasswordPolicy.checkNewPassword("bob", "密码密码密码".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(7, PasswordPolicy.checkNewPassword("bobby1", "Bobby1".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(8, PasswordPolicy.checkNewPassword("bob", "password".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(0, PasswordPolicy.checkNewPassword("bob", "Good_Pass1".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertFalse(PasswordPolicy.accepts("Good Pass1", regex), "spaces are never silently trimmed or accepted");
    }
}
