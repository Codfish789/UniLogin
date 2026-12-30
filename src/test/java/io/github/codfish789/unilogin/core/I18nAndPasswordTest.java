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
        assertEquals(170, en.size(), "en_us key count (all locales share the same keys and placeholders)");
        assertNotNull(en.get("unilogin.cmd.gui.disabled"), "forced-CHAT /login gui refusal key");
        assertEquals("[{prefix}]", placeholders(en.get("unilogin.cmd.gui.disabled")),
                "gui.disabled only has {prefix}");
        assertEquals("Save password on trusted devices only", en.get("unilogin.gui.checkbox.rememberPassword"),
                "remember-password checkbox label");
        assertEquals("[]", placeholders(en.get("unilogin.gui.checkbox.rememberPassword")),
                "remember-password label has no placeholders");
        assertNotNull(en.get("unilogin.gui.error.register_ip_limit"), "GUI ip-limit key present");
        assertEquals("[]", placeholders(en.get("unilogin.gui.error.register_ip_limit")),
                "GUI ip-limit key carries no fabricated {limit}");
        assertEquals("[{limit}]", placeholders(en.get("unilogin.error.register_ip_limit")),
                "server chat ip-limit template keeps {limit}");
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
     * 2026-12-25 UX clarification: the "smallest title" is the actionbar above the hotbar, not the
     * subtitle. Subtitles must be static command hints only (no countdown), and every locale's
     * actionbar template must carry both {seconds} and {attempts} with formatting.
     */
    @Test
    void reminderTextsPutCommandInSubtitleAndCountdownInActionbar() {
        I18n i18n = new I18n("en_us", tmp, null);
        for (String loc : I18n.BUILTIN) {
            String reg = i18n.text(loc, "unilogin.reminder.subtitle.register");
            String login = i18n.text(loc, "unilogin.reminder.subtitle.login");
            assertTrue(reg.contains("/register"), loc + " register subtitle hints /register");
            assertTrue(login.contains("/login"), loc + " login subtitle hints /login");
            assertFalse(reg.contains("{seconds}") || login.contains("{seconds}"),
                    loc + " subtitle must not carry a countdown placeholder");
            assertFalse(I18n.stripFormatting(reg).matches(".*\\d+\\s*(s|秒|초|с)\\b.*"),
                    loc + " register subtitle must not carry a seconds value: " + reg);
            String bar = i18n.text(loc, "unilogin.reminder.actionbar", "seconds", 49, "attempts", 3);
            assertFalse(bar.contains("{seconds}") || bar.contains("{attempts}"),
                    loc + " actionbar placeholders resolved");
            assertTrue(bar.contains("&6") && !bar.contains("&l"), loc + " actionbar numbers gold, non-bold v2: " + bar);
            String plain = I18n.stripFormatting(bar);
            assertTrue(plain.contains("49"), loc + " actionbar carries seconds: " + plain);
            assertTrue(plain.contains("3"), loc + " actionbar carries attempts: " + plain);
            // Localized labels, not hard-coded English, for the non-English locales.
            if (!"en_us".equals(loc)) {
                assertFalse(plain.contains("Time left"), loc + " label must be localized: " + plain);
                assertFalse(plain.contains("Attempts left"), loc + " label must be localized: " + plain);
            }
        }
        String en = I18n.stripFormatting(i18n.text("en_us", "unilogin.reminder.actionbar",
                "seconds", 119, "attempts", 3));
        assertTrue(en.contains("Time left: 119s") && en.contains("Attempts left: 3"), "en actionbar: " + en);
        // task-161: zh actionbar wording/spacing must match UX_STANDARD exactly ("剩余次数", space before 秒).
        assertEquals("&7剩余时间：&6{seconds} 秒  &8·  &7剩余次数：&6{attempts}",
                i18n.snapshot("zh_cn").get("unilogin.reminder.actionbar"),
                "zh_cn actionbar template is the UX_STANDARD wording");
        assertEquals("剩余时间：49 秒  ·  剩余次数：3",
                I18n.stripFormatting(i18n.text("zh_cn", "unilogin.reminder.actionbar", "seconds", 49, "attempts", 3)),
                "zh_cn actionbar rendered text (spaces + 剩余次数)");
        assertEquals("剩餘時間：49 秒  ·  剩餘次數：3",
                I18n.stripFormatting(i18n.text("zh_tw", "unilogin.reminder.actionbar", "seconds", 49, "attempts", 3)),
                "zh_tw actionbar rendered text (spaces + 剩餘次數)");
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
