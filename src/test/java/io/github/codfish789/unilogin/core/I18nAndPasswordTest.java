package io.github.codfish789.unilogin.core;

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
            // Vanilla v2 (2026-12-27): subtitle is the command hint ONLY (no countdown/seconds) and
            // NOT bold; the actionbar carries {seconds} + {attempts} with gray labels, gold numbers
            // (non-bold) and a dark-gray dot.
            assertEquals("[]", placeholders(m.get("unilogin.reminder.subtitle.register")),
                    loc + " register subtitle must not carry a countdown");
            assertEquals("[]", placeholders(m.get("unilogin.reminder.subtitle.login")),
                    loc + " login subtitle must not carry a countdown");
            assertEquals("[{attempts}, {seconds}]", placeholders(m.get("unilogin.reminder.actionbar")),
                    loc + " actionbar placeholders");
            String bar = m.get("unilogin.reminder.actionbar");
            assertTrue(bar.contains("&7") && bar.contains("&6") && bar.contains("&8·"),
                    loc + " actionbar style: gray label + gold number + dark-gray dot: " + bar);
            assertFalse(bar.contains("&l"), loc + " actionbar must be non-bold: " + bar);
            assertFalse(m.get("unilogin.reminder.subtitle.register").contains("&l"),
                    loc + " subtitle must be non-bold");
            assertFalse(m.get("unilogin.reminder.subtitle.login").contains("&l"),
                    loc + " subtitle must be non-bold");
            assertTrue(!m.get("unilogin.reminder.subtitle.login").contains("秒")
                    && !m.get("unilogin.reminder.subtitle.login").matches(".*\\{seconds\\}.*"),
                    loc + " subtitle must not contain seconds");
        }
        assertEquals("&7Time left: &6{seconds}s  &8·  &7Attempts left: &6{attempts}",
                en.get("unilogin.reminder.actionbar"));
        assertEquals("&7剩余时间：&6{seconds} 秒  &8·  &7剩余次数：&6{attempts}",
                i18n.snapshot("zh_cn").get("unilogin.reminder.actionbar"));
        assertEquals("&b/register&r &7<password> <confirm>", en.get("unilogin.reminder.subtitle.register"));
        assertEquals("Save password on trusted devices only", en.get("unilogin.gui.checkbox.rememberPassword"));
        assertEquals("仅在可信设备上记住密码", i18n.snapshot("zh_cn").get("unilogin.gui.checkbox.rememberPassword"));
        assertEquals("&b/login&r &7<password>", en.get("unilogin.reminder.subtitle.login"));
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
        assertEquals(5, PasswordPolicy.checkNewPassword("bob", ("a".repeat(65)).getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(6, PasswordPolicy.checkNewPassword("bob", "abc def".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(6, PasswordPolicy.checkNewPassword("bob", "abc\"def".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(6, PasswordPolicy.checkNewPassword("bob", "密码密码密码".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(7, PasswordPolicy.checkNewPassword("bobby1", "Bobby1".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(8, PasswordPolicy.checkNewPassword("bob", "password".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertEquals(0, PasswordPolicy.checkNewPassword("bob", "Good_Pass1".getBytes(StandardCharsets.UTF_8), regex, 6, 64, true, list));
        assertFalse(PasswordPolicy.accepts("Good Pass1", regex), "spaces are never silently trimmed or accepted");
    }
}
