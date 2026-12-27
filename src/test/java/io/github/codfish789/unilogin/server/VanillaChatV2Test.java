package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.i18n.I18n;
import io.github.codfish789.unilogin.protocol.Frames;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Vanilla UI style v2 (2026-12-27) for 1.6.4-Forge: chat legacy palette, one [UniLogin]
 * prefix per player-facing line, six en/zh sample sentences, and invalid_password carrying
 * the REAL remaining attempts.
 */
public class VanillaChatV2Test {

    private static final String PREFIX = "[UniLogin] ";

    private static I18n load() {
        File dir = new File("build/test-db/vanilla-v2-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        return I18n.load(dir, "en_us", "config/unilogin/lang",
                new java.util.HashSet<String>(java.util.Arrays.asList("/login gui", "/unilogin gui")));
    }

    private static String chat(I18n i18n, String loc, String key, String... kv) {
        Map<String, String> ph = new HashMap<String, String>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            ph.put(kv[i], kv[i + 1]);
        }
        return i18n.renderChat(loc, key, ph).plain();
    }

    @Test
    public void sixSamplesEnZhMatchPilotWordingAndPunctuation() {
        I18n i18n = load();

        // ---- en_us: guide register / login, reminder, error, success, logout
        assertEquals(PREFIX + "Not registered. Use /register <password> <confirm>.",
                chat(i18n, "en_us", "unilogin.chat.guide.register"));
        assertEquals(PREFIX + "Please log in: /login <password>.",
                chat(i18n, "en_us", "unilogin.chat.guide.login"));
        assertEquals(PREFIX + "Not registered yet (42s left). Use /register <password> <confirm>.",
                chat(i18n, "en_us", "unilogin.chat.guide.reminderRegister", "seconds", "42"));
        assertEquals(PREFIX + "Please log in: /login <password> (42s left).",
                chat(i18n, "en_us", "unilogin.chat.guide.reminder", "seconds", "42"));
        assertEquals(PREFIX + "Incorrect password. 2 attempts left.",
                chat(i18n, "en_us", "unilogin.error.invalid_password", "attempts", "2"));
        assertEquals(PREFIX + "Login successful. Welcome back!",
                chat(i18n, "en_us", "unilogin.chat.login.success"));
        assertEquals(PREFIX + "Logged out. Use /login <password>.",
                chat(i18n, "en_us", "unilogin.chat.logout.success"));

        // ---- zh_cn: same six samples with v2 punctuation (full-width comma/full stop).
        assertEquals(PREFIX + "尚未注册，请使用 /register <密码> <确认密码>。",
                chat(i18n, "zh_cn", "unilogin.chat.guide.register"));
        assertEquals(PREFIX + "请登录：/login <密码>。",
                chat(i18n, "zh_cn", "unilogin.chat.guide.login"));
        assertEquals(PREFIX + "仍未注册（剩余 42 秒），请使用 /register <密码> <确认密码>。",
                chat(i18n, "zh_cn", "unilogin.chat.guide.reminderRegister", "seconds", "42"));
        assertEquals(PREFIX + "请登录：/login <密码>（剩余 42 秒）。",
                chat(i18n, "zh_cn", "unilogin.chat.guide.reminder", "seconds", "42"));
        assertEquals(PREFIX + "密码错误，还可尝试 2 次。",
                chat(i18n, "zh_cn", "unilogin.error.invalid_password", "attempts", "2"));
        assertEquals(PREFIX + "登录成功，欢迎回来！",
                chat(i18n, "zh_cn", "unilogin.chat.login.success"));
        assertEquals(PREFIX + "已登出。 请使用 /login <密码>。",
                chat(i18n, "zh_cn", "unilogin.chat.logout.success"));
    }

    @Test
    public void invalidPasswordCarriesAttemptsInEveryLocaleAndNeverLeaksPlaceholder() {
        I18n i18n = load();
        for (String loc : I18n.BUILTIN_LOCALES) {
            String raw = i18n.raw(loc, "unilogin.error.invalid_password");
            assertNotNull(loc, raw);
            assertTrue(loc + " invalid_password needs {attempts}: " + raw, raw.contains("{attempts}"));
            assertTrue(loc + " invalid_password must be red", raw.startsWith("&c"));
            assertTrue(loc + " invalid_password number must be gold", raw.contains("&6{attempts}"));
            for (int attempts : new int[]{2, 1}) {
                String plain = chat(i18n, loc, "unilogin.error.invalid_password", "attempts",
                        Integer.toString(attempts));
                assertFalse(loc + " leaked placeholder: " + plain, plain.contains("{attempts}"));
                assertTrue(loc + " must show real attempts: " + plain, plain.contains(Integer.toString(attempts)));
                assertTrue(loc + " must carry the [UniLogin] prefix: " + plain, plain.startsWith(PREFIX));
            }
        }
        // en span palette: red error text + gold number.
        Map<String, String> ph = Collections.singletonMap("attempts", "2");
        I18n.Message m = i18n.renderChat("en_us", "unilogin.error.invalid_password", ph);
        boolean red = false, gold = false;
        for (I18n.Span sp : m.spans) {
            if ("red".equals(sp.color) && sp.text.contains("Incorrect password.")) red = true;
            if ("gold".equals(sp.color) && "2".equals(sp.text.trim())) gold = true;
        }
        assertTrue("error text red", red);
        assertTrue("attempts number gold", gold);
    }

    @Test
    public void prefixAutoAddedOnceAndClickableSpansPreserved() {
        I18n i18n = load();
        // A template without {prefix} (invalid_password) still gets the legacy [UniLogin] prefix
        // through renderChat; the non-chat render() does not add one (console/log path).
        String noPrefix = i18n.render("en_us", "unilogin.error.invalid_password",
                Collections.singletonMap("attempts", "1")).plain();
        assertFalse("plain render must not auto-prefix (console/log)", noPrefix.startsWith(PREFIX));
        String withPrefix = chat(i18n, "en_us", "unilogin.error.invalid_password", "attempts", "1");
        assertTrue(withPrefix, withPrefix.startsWith(PREFIX));
        assertEquals("exactly one prefix", 1, count(withPrefix, "[UniLogin]"));
        // A template that already renders {prefix} is not duplicated.
        String guide = chat(i18n, "en_us", "unilogin.chat.guide.login");
        assertEquals("existing prefix not duplicated", 1, count(guide, "[UniLogin]"));
        assertTrue(guide.startsWith(PREFIX));
        // Clickable button template keeps its clickable span after the prefix is prepended.
        I18n.Message btn = i18n.renderChat("en_us", "unilogin.chat.button.gui",
                Collections.<String, String>emptyMap());
        assertTrue(btn.plain(), btn.plain().startsWith(PREFIX));
        boolean clickable = false;
        for (I18n.Span sp : btn.spans) {
            if ("/login gui".equals(sp.clickCommand)) {
                clickable = true;
            }
        }
        assertTrue("clickable span preserved", clickable);
        assertTrue(btn.plain().contains("[Window login]"));
        // null message stays null (defensive).
        assertTrue(i18n.ensureChatPrefix("en_us", null) == null);
    }

    @Test
    public void legacyPaletteUsesOnlyVanillaColorsAndNoBoldInSubtitleActionbar() {
        I18n i18n = load();
        for (String loc : I18n.BUILTIN_LOCALES) {
            String subReg = i18n.raw(loc, "unilogin.reminder.subtitle.register");
            String subLog = i18n.raw(loc, "unilogin.reminder.subtitle.login");
            String bar = i18n.raw(loc, "unilogin.reminder.actionbar");
            String guide = i18n.raw(loc, "unilogin.chat.guide.register");
            assertTrue(loc + " subtitle register command aqua", subReg.contains("&b"));
            assertTrue(loc + " subtitle login command aqua", subLog.contains("&b"));
            assertTrue(loc + " subtitle args gray", subReg.contains("&7") && subLog.contains("&7"));
            assertFalse(loc + " subtitle no bold", subReg.contains("&l") || subLog.contains("&l"));
            assertFalse(loc + " subtitle no hex", subReg.contains("#") || subLog.contains("#"));
            assertTrue(loc + " actionbar numbers gold", bar.contains("&6{seconds}") && bar.contains("&6{attempts}"));
            assertTrue(loc + " actionbar labels gray", bar.contains("&7"));
            assertTrue(loc + " actionbar separator dark gray", bar.contains("&8·"));
            assertFalse(loc + " actionbar no bold", bar.contains("&l"));
            assertFalse(loc + " actionbar no hex", bar.contains("#"));
            assertTrue(loc + " guide yellow text", guide.contains("&e"));
            assertTrue(loc + " guide green command", guide.contains("&a/register"));
            assertTrue(loc + " guide gray args", guide.contains("&7"));
            assertFalse(loc + " chat no hex", guide.contains("#"));
            assertTrue(loc + " guide has {prefix}", guide.contains("{prefix}"));
        }
        // Subtitle / actionbar span weights (en): command aqua normal, args gray normal,
        // actionbar all normal weight, numbers gold.
        I18n.Message sub = i18n.render("en_us", "unilogin.reminder.subtitle.register",
                Collections.<String, String>emptyMap(), false);
        boolean aquaCmd = false, grayArgs = false;
        for (I18n.Span sp : sub.spans) {
            assertFalse("subtitle must not be bold: " + sp.text, sp.bold);
            if ("aqua".equals(sp.color) && sp.text.contains("/register")) aquaCmd = true;
            if ("gray".equals(sp.color) && sp.text.contains("<password>")) grayArgs = true;
        }
        assertTrue(aquaCmd);
        assertTrue(grayArgs);
        Map<String, String> ph = new HashMap<String, String>();
        ph.put("seconds", "60");
        ph.put("attempts", "3");
        I18n.Message bar = i18n.render("en_us", "unilogin.reminder.actionbar", ph, false);
        boolean goldNumber = false;
        for (I18n.Span sp : bar.spans) {
            assertFalse("actionbar must not be bold: " + sp.text, sp.bold);
            if ("gold".equals(sp.color) && sp.text.contains("60")) goldNumber = true;
        }
        assertTrue(goldNumber);
    }

    @Test
    public void playerChatPathsUseRenderChatButConsolePathDoesNot() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java")),
                StandardCharsets.UTF_8);
        // sendChat (always player-bound): renderChat guarantees exactly one prefix.
        assertTrue(src.contains("sendComponent(p, toComponent(i18n.renderChat(locale, key, ph)));"));
        // reply(): player branch uses renderChat; console branch keeps plain render (no prefix).
        int start = src.indexOf("private void reply(CmdSender cs, String key, Map<String, String> placeholders)");
        int usage = src.indexOf("private void replyUsage", start);
        assertTrue(start > 0 && usage > start);
        String method = src.substring(start, usage);
        int player = method.indexOf("if (cs.player != null)");
        int console = method.indexOf("} else {", player);
        String playerBranch = method.substring(player, console);
        String consoleBranch = method.substring(console);
        assertTrue("player reply uses renderChat", playerBranch.contains("i18n.renderChat(locale, key, ph)"));
        assertFalse("console reply must not use renderChat", consoleBranch.contains("renderChat"));
        assertTrue("console reply renders without auto-prefix",
                consoleBranch.contains("i18n.render(locale, key, ph, true)"));
        // Real attempts are filled at the /login chat failure call site (not the 0 placeholder).
        assertTrue(src.contains("iph.put(\"attempts\", Integer.toString(remaining));"));
        assertTrue(src.contains("reply(cs, \"unilogin.error.invalid_password\", iph);"));
        // Compact chat reminder lines go through LegacyReminder's prefix auto-add.
        assertTrue(src.contains("LegacyReminder.compactLines"));
    }

    private static int count(String s, String needle) {
        int n = 0, i = 0;
        while ((i = s.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }
}
