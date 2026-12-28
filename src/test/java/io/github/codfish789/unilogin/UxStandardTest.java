package io.github.codfish789.unilogin;

import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.ConfigLoader;
import io.github.codfish789.unilogin.core.I18n;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.ReminderStyle;
import io.github.codfish789.unilogin.core.client.StyledTemplate;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.protocol.Protocol;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Post-preview UX_STANDARD tests (main docs/UX_STANDARD.md): new protocol config defaults and
 * validation, persistent title/chat reminder policy, AuthMe-style GUI view policy (heading,
 * countdown deadline, attempts, logout chat, guide selection) and isolationMode lockdown/void
 * policy. Pure Java only; Minecraft-facing behaviour is recorded in docs/VERIFICATION.md.
 */
class UxStandardTest {
    private static final Logger LOG = LoggerFactory.getLogger(UxStandardTest.class);

    private static Config parseDefault() {
        List<String> invalid = new ArrayList<>();
        Config c = ConfigLoader.parse(JsonParser.parseString(Config.DEFAULT_JSON).getAsJsonObject(), invalid, LOG);
        assertTrue(invalid.isEmpty(), "default config has invalid keys: " + invalid);
        return c;
    }

    private static Config parseWith(String from, String to) {
        String json = Config.DEFAULT_JSON.replace(from, to);
        assertNotEquals(Config.DEFAULT_JSON, json, "replacement did not apply: " + from);
        List<String> invalid = new ArrayList<>();
        Config c = ConfigLoader.parse(JsonParser.parseString(json).getAsJsonObject(), invalid, LOG);
        return c;
    }

    // ------------------------------------------------------------------ config

    @Test
    void defaultConfigHasUxStandardKeysAndValues() {
        Config c = parseDefault();
        assertEquals(10, c.chatReminderIntervalSeconds, "chatReminderIntervalSeconds default 10");
        assertEquals("title", c.chatReminderDisplay, "chatReminderDisplay default title");
        assertEquals("void", c.isolationMode, "isolationMode default void");
        assertTrue(Config.DEFAULT_JSON.contains("\"chatReminderDisplay\": \"title\""));
        assertTrue(Config.DEFAULT_JSON.contains("\"isolationMode\": \"void\""));
        assertTrue(Config.DEFAULT_JSON.contains("\"chatReminderIntervalSeconds\": 10"));
        // existing defaults stay unchanged (RUNTIME baseline)
        assertEquals(60, c.authTimeoutSeconds);
        assertEquals(3, c.maxFailuresPerConnection);
    }

    @Test
    void newKeysAreCaseInsensitiveTrimmedAndInvalidValuesFallBackWithReport() {
        Config c = parseWith("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \"  CHAT  \"");
        List<String> invalid = new ArrayList<>();
        c = ConfigLoader.parse(JsonParser.parseString(Config.DEFAULT_JSON
                .replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \"  CHAT  \"")
                .replace("\"isolationMode\": \"void\"", "\"isolationMode\": \" LockDown \"")).getAsJsonObject(), invalid, LOG);
        assertTrue(invalid.isEmpty(), "valid values (trim/case) must not be reported invalid: " + invalid);
        assertEquals("chat", c.chatReminderDisplay);
        assertEquals("lockdown", c.isolationMode, "explicit lockdown stays available");

        invalid.clear();
        c = ConfigLoader.parse(JsonParser.parseString(Config.DEFAULT_JSON
                .replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \"banner\"")
                .replace("\"isolationMode\": \"void\"", "\"isolationMode\": \"jail\"")).getAsJsonObject(), invalid, LOG);
        assertEquals("title", c.chatReminderDisplay, "invalid chatReminderDisplay falls back to title");
        assertEquals("void", c.isolationMode, "invalid isolationMode falls back to void");
        assertTrue(invalid.contains("protocol.chatReminderDisplay"));
        assertTrue(invalid.contains("protocol.isolationMode"));
        // non-string / missing isolationMode falls back to void (default), reported for non-string
        invalid.clear();
        c = ConfigLoader.parse(JsonParser.parseString(Config.DEFAULT_JSON
                .replace("\"isolationMode\": \"void\"", "\"isolationMode\": 5")).getAsJsonObject(), invalid, LOG);
        assertEquals("void", c.isolationMode, "non-string isolationMode -> void");
        assertTrue(invalid.contains("protocol.isolationMode"));
        invalid.clear();
        c = ConfigLoader.parse(JsonParser.parseString(Config.DEFAULT_JSON
                .replace(",\n    \"isolationMode\": \"void\"", "")).getAsJsonObject(), invalid, LOG);
        assertEquals("void", c.isolationMode, "missing isolationMode -> void");
        assertTrue(invalid.isEmpty(), "missing key is not invalid: " + invalid);
    }

    @Test
    void reminderIntervalRangeAndZero() {
        Config off = parseWith("\"chatReminderIntervalSeconds\": 10", "\"chatReminderIntervalSeconds\": 0");
        assertEquals(0, off.chatReminderIntervalSeconds);
        assertFalse(ClientViewPolicy.reminderEnabled(0));
        assertFalse(ClientViewPolicy.persistentTitleEnabled(off.chatReminderDisplay, 0));
        assertTrue(ClientViewPolicy.reminderEnabled(10));
        assertTrue(ClientViewPolicy.persistentTitleEnabled("title", 10));
        assertFalse(ClientViewPolicy.persistentTitleEnabled("chat", 10));
        // out of range -> default 10 + reported
        List<String> invalid = new ArrayList<>();
        Config big = ConfigLoader.parse(JsonParser.parseString(Config.DEFAULT_JSON
                .replace("\"chatReminderIntervalSeconds\": 10", "\"chatReminderIntervalSeconds\": 999")).getAsJsonObject(), invalid, LOG);
        assertEquals(10, big.chatReminderIntervalSeconds);
        assertTrue(invalid.contains("protocol.chatReminderIntervalSeconds"));
    }

    // ------------------------------------------------------------------ reminder style / title

    @Test
    void titleIsPersistentAndGradientIsMulticolor() {
        assertEquals(0, ReminderStyle.TITLE_FADE_IN_TICKS);
        assertTrue(ReminderStyle.TITLE_STAY_TICKS >= 100_000, "persistent stay");
        assertEquals(0, ReminderStyle.TITLE_FADE_OUT_TICKS);
        assertEquals(1000L, ReminderStyle.SUBTITLE_REFRESH_MS);
        assertEquals(20, ReminderStyle.ACTIONBAR_REFRESH_TICKS);
        assertEquals(1000L, ReminderStyle.ACTIONBAR_REFRESH_MS);
        assertEquals(3, ReminderStyle.remainingAttemptsForDisplay(3));
        assertEquals(0, ReminderStyle.remainingAttemptsForDisplay(0xFF), "0xFF unknown never shown");
        assertEquals(0, ReminderStyle.remainingAttemptsForDisplay(-1));
        assertEquals(ReminderStyle.TITLE_FROM_RGB, ReminderStyle.gradientRgb(0, 5));
        assertEquals(ReminderStyle.TITLE_TO_RGB, ReminderStyle.gradientRgb(4, 5));
        assertNotEquals(ReminderStyle.gradientRgb(0, 5), ReminderStyle.gradientRgb(2, 5), "gradient is multi-color");
        assertEquals(ReminderStyle.TITLE_FROM_RGB, ReminderStyle.gradientRgb(-5, 5), "clamps low index");
        assertEquals(ReminderStyle.TITLE_TO_RGB, ReminderStyle.gradientRgb(99, 5), "clamps high index");
        // brackets differ from title gradient endpoints (colored brackets)
        assertNotEquals(ReminderStyle.TITLE_OPEN_BRACKET_RGB, ReminderStyle.TITLE_CLOSE_BRACKET_RGB);
    }

    @Test
    void countdownRoundsUpClampsAndNeverGoesNegative() {
        long now = 1_000_000L;
        assertEquals(60, ReminderStyle.remainingSeconds(now + 60_000L, now));
        assertEquals(60, ReminderStyle.remainingSeconds(now + 59_001L, now), "ceil");
        assertEquals(1, ReminderStyle.remainingSeconds(now + 1L, now), "minimum 1 while deadline is armed");
        assertEquals(1, ReminderStyle.remainingSeconds(now - 5_000L, now), "expired shows 1 (server kicks at 0)");
        assertEquals(3600, ReminderStyle.remainingSeconds(now + 99_000_000L, now), "upper clamp");
    }

    // ------------------------------------------------------------------ GUI view policy

    @Test
    void headingIsFormNameAndAttemptsOnLoginAndRegisterWithRealCount() {
        assertEquals("unilogin.gui.title.register", ClientViewPolicy.headingKey(Protocol.FORM_REGISTER));
        assertEquals("unilogin.gui.title.login", ClientViewPolicy.headingKey(Protocol.FORM_LOGIN));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 3));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 1));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 0));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 3),
                "Register failures share the per-connection failure budget -> attempts shown on Register");
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 0));
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 0xFF), "0xFF = unknown -> hidden");
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 0xFF), "0xFF = unknown -> hidden on Register too");
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 255));
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, -1));
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 255));
    }

    @Test
    void authDeadlineDoesNotResetOnChallengeRotationAndOnlyClampsEarlier() {
        long now = 10_000L;
        long deadline = now + 60_000L;
        // rotated Challenge (remaining 60 again) must not extend the existing deadline
        assertEquals(deadline, ClientViewPolicy.adoptOrClampDeadline(deadline, now + 20_000L, 60));
        // authoritative snapshot may pull the deadline earlier
        assertEquals(now + 20_000L + 15_000L, ClientViewPolicy.adoptOrClampDeadline(deadline, now + 20_000L, 15));
        // no live deadline (new episode / REAUTH): adopt now + remaining
        assertEquals(now + 60_000L, ClientViewPolicy.adoptOrClampDeadline(0L, now, 60));
        assertEquals(now + 60_000L, ClientViewPolicy.adoptOrClampDeadline(now - 1L, now, 60));
        // 0 remaining -> now (never extends)
        assertEquals(now, ClientViewPolicy.adoptOrClampDeadline(deadline, now, 0));
    }

    @Test
    void chatGuideSelectionAndLogoutLinePolicy() {
        // Register form switching to chat always guides /register (never /login)
        assertEquals("unilogin.chat.guide.register", ClientViewPolicy.chatGuideKey(true, true));
        assertEquals("unilogin.chat.guide.register", ClientViewPolicy.chatGuideKey(false, true));
        assertEquals("unilogin.chat.guide.chatMode", ClientViewPolicy.chatGuideKey(true, false));
        assertEquals("unilogin.chat.guide.login", ClientViewPolicy.chatGuideKey(false, false));

        assertEquals(ClientViewPolicy.LogoutChat.NONE, ClientViewPolicy.logoutChat(true, true),
                "GUI compatible /logout: no chat line, GUI reopens");
        assertEquals(ClientViewPolicy.LogoutChat.WINDOW_BUTTON, ClientViewPolicy.logoutChat(true, false),
                "CHAT compatible /logout: one line + [Window login]");
        assertEquals(ClientViewPolicy.LogoutChat.COMMAND_HINT, ClientViewPolicy.logoutChat(false, false),
                "vanilla /logout: one line + /login usage hint");
        assertEquals("unilogin.chat.register.success", ClientViewPolicy.authSuccessChatKey(true));
        assertEquals("unilogin.chat.login.success", ClientViewPolicy.authSuccessChatKey(false));
    }

    @Test
    void clientInteractionLockOnlyWhileAuthPending() {
        assertTrue(ClientViewPolicy.interactionLocked(true, false, false, false));
        assertFalse(ClientViewPolicy.interactionLocked(false, false, false, false), "no Challenge -> never locked (exempt/other server)");
        assertFalse(ClientViewPolicy.interactionLocked(true, true, false, false), "authenticated -> unlocked");
        assertFalse(ClientViewPolicy.interactionLocked(true, false, true, false), "incompatible -> chat fallback, no local lock");
        assertFalse(ClientViewPolicy.interactionLocked(true, false, false, true), "kick pending -> unlocked");
    }

    // ------------------------------------------------------------------ isolation policy

    @Test
    void isolationModeDefaultVoidAndLockdownOptionalWithStrictOptions() {
        assertTrue(IsolationPolicy.isValidMode(" lockDown "));
        assertTrue(IsolationPolicy.isValidMode("VOID"));
        assertFalse(IsolationPolicy.isValidMode("spectator"));
        assertFalse(IsolationPolicy.isValidMode(null));
        assertEquals("void", IsolationPolicy.normalizeMode(" VoId "));
        assertEquals("void", IsolationPolicy.normalizeMode("bogus"), "invalid -> default void");
        assertEquals("void", IsolationPolicy.normalizeMode(null));
        assertEquals("void", IsolationPolicy.DEFAULT_MODE);
        assertEquals("void", IsolationPolicy.effectiveMode(null, false, false), "missing/invalid -> void");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("lockdown", false, false), "explicit lockdown kept");
        assertEquals("void", IsolationPolicy.effectiveMode("void", false, false));
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", true, false), "safeSpawn conflict -> lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", false, true), "inventoryBackup conflict -> lockdown");
        assertFalse(IsolationPolicy.voidUsable("void", true, true));
        assertTrue(IsolationPolicy.voidUsable("void", false, false));
        assertFalse(IsolationPolicy.voidUsable("lockdown", false, false));
        assertTrue(IsolationPolicy.movementFrozen(true, true));
        assertFalse(IsolationPolicy.movementFrozen(true, false), "lockdown keeps legacy tick pull-back");
        assertFalse(IsolationPolicy.movementFrozen(false, true));
        assertTrue(IsolationPolicy.movedBeyond(0.0101, 0, 0, 0, 0, 0, IsolationPolicy.VOID_MOVE_EPSILON));
        assertFalse(IsolationPolicy.movedBeyond(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, IsolationPolicy.VOID_MOVE_EPSILON));
        assertEquals("unilogin:void", IsolationPolicy.VOID_DIMENSION);
    }

    @Test
    void voidSpotsAreDeterministicAndAtLeast512BlocksApart() {
        java.util.UUID a = java.util.UUID.fromString("00000000-0000-0000-0000-000000000001");
        java.util.UUID b = java.util.UUID.fromString("00000000-0000-0000-0000-000000000800");
        IsolationPolicy.VoidSpot sa = IsolationPolicy.voidSpot(a);
        IsolationPolicy.VoidSpot sa2 = IsolationPolicy.voidSpot(a);
        IsolationPolicy.VoidSpot sb = IsolationPolicy.voidSpot(b);
        assertEquals(sa, sa2, "same UUID -> same void spot");
        double dx = Math.abs(sa.x() - sb.x());
        double dz = Math.abs(sa.z() - sb.z());
        assertTrue(Math.max(dx, dz) >= 512.0, "different players at least 512 blocks apart in x or z");
        assertEquals(IsolationPolicy.VOID_Y, sa.y());
        assertTrue(Math.abs(sa.x()) < 30_000_000 && Math.abs(sa.z()) < 30_000_000, "inside world border");
        // spot is a block centre (+0.5)
        assertEquals(0.5, Math.abs(sa.x() % 1.0), 1e-9);
        assertEquals(0.5, Math.abs(sa.z() % 1.0), 1e-9);
    }

    @Test
    void returnDimensionNeverSendsPlayerBackToVoid() {
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension(null));
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension(""));
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension("unilogin:void"), "stale void -> overworld");
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension("not a dim"));
        assertEquals("minecraft:the_nether", IsolationPolicy.returnDimension("minecraft:the_nether"));
        assertTrue(IsolationPolicy.isVoidDimension("unilogin:void"));
        assertFalse(IsolationPolicy.isVoidDimension("minecraft:overworld"));
    }

    // ------------------------------------------------------------------ i18n / copy

    @Test
    void uxStandardCopyIsPresentInAllTenLocales() {
        Config cfg = parseDefault();
        I18n i18n = new I18n(java.nio.file.Path.of("").toAbsolutePath(), cfg);
        assertTrue(i18n.isComplete(), "10 locales cover the same keys with the same placeholders");
        assertEquals(10, I18n.BUILTIN_LOCALES.size());
        for (String loc : I18n.BUILTIN_LOCALES) {
                for (String key : List.of("unilogin.reminder.title.register", "unilogin.reminder.title.login",
                        "unilogin.reminder.subtitle.register", "unilogin.reminder.subtitle.login",
                        "unilogin.reminder.actionbar",
                        "unilogin.gui.title.login", "unilogin.gui.title.register",
                    "unilogin.gui.button.showPassword", "unilogin.gui.button.hidePassword",
                    "unilogin.gui.label.countdown", "unilogin.gui.label.remainingAttempts",
                    "unilogin.chat.guide.register", "unilogin.chat.guide.login",
                    "unilogin.chat.guide.chatMode", "unilogin.chat.guide.reminder",
                    "unilogin.chat.guide.reminderRegister", "unilogin.chat.logout.success")) {
                String v = i18n.template(loc, key);
                assertTrue(v != null && !v.isEmpty(), loc + " missing " + key);
            }
        }
        // heading only shows form name (no product suffix);
        assertEquals("Login", i18n.template("en_us", "unilogin.gui.title.login"));
        assertEquals("Register", i18n.template("en_us", "unilogin.gui.title.register"));
        assertEquals("Set Password", i18n.template("en_us", "unilogin.gui.title.setPassword"));
        assertEquals("Switch to chat commands", i18n.template("en_us", "unilogin.gui.button.switchToChat"));
        // reminder titles must never contain the product name
        for (String loc : I18n.BUILTIN_LOCALES) {
            String tr = i18n.template(loc, "unilogin.reminder.title.register").toLowerCase(Locale.ROOT);
            String tl = i18n.template(loc, "unilogin.reminder.title.login").toLowerCase(Locale.ROOT);
            assertFalse(tr.contains("unilogin") || tl.contains("unilogin"), loc + " reminder title contains product name");
        }
        // Register guide never tells an unregistered player to /login
        String guide = i18n.template("en_us", "unilogin.chat.guide.register");
        assertTrue(guide.contains("/register"));
        assertFalse(guide.contains("/login"));
        assertTrue(guide.contains("{prefix}"));
        // Login guide is short, has the clickable Window login button placeholder and no long sentence
        String login = i18n.template("en_us", "unilogin.chat.guide.login");
        assertTrue(login.contains("/login &7<password>"));
        assertTrue(login.contains("{guiButton}"));
        assertTrue(login.length() < 120, "login guide is short: " + login);
        // logout is a short single line and the button is a single clickable bracket label
        assertTrue(i18n.template("en_us", "unilogin.chat.logout.success").length() < 60);
        assertTrue(i18n.template("en_us", "unilogin.chat.button.gui").contains("[[[Window login]|/login gui]]"));
        // 2026-12-25 final standard: subtitle is command-only (no seconds); the actionbar carries
        // the countdown + real remaining attempts for every locale.
        String subR = i18n.template("en_us", "unilogin.reminder.subtitle.register");
        String subL = i18n.template("en_us", "unilogin.reminder.subtitle.login");
        assertTrue(subR.contains("/register") && !subR.contains("{seconds}") && !subR.contains("seconds"));
        assertTrue(subL.contains("/login") && !subL.contains("{seconds}") && !subL.contains("seconds"));
        for (String loc : I18n.BUILTIN_LOCALES) {
            String bar = i18n.template(loc, "unilogin.reminder.actionbar");
            assertTrue(bar.contains("{seconds}") && bar.contains("{attempts}"), loc + " actionbar placeholders: " + bar);
            String subReg = i18n.template(loc, "unilogin.reminder.subtitle.register");
            String subLog = i18n.template(loc, "unilogin.reminder.subtitle.login");
            assertFalse(subReg.contains("{seconds}") || subLog.contains("{seconds}"), loc + " subtitle still has seconds");
        }
        assertEquals("Time left: 59s  ·  Attempts left: 3", i18n.plain("en_us", "unilogin.reminder.actionbar",
                Map.of("seconds", "59", "attempts", "3")));
        assertEquals("剩余时间：59 秒  ·  剩余次数：3", i18n.plain("zh_cn", "unilogin.reminder.actionbar",
                Map.of("seconds", "59", "attempts", "3")));
        assertTrue(i18n.plain("en_us", "unilogin.chat.button.gui", Map.of()).equals("[Window login] (/login gui)"));
    }

    // ------------------------------------------------------------------ styled subtitle (no legacy §)

    @Test
    void styledTemplateParserProducesRealStyledRuns() {
        // &a A -> green; &l B -> green bold; &r C -> default; &zD -> literal unknown code
        List<StyledTemplate.Run> runs = StyledTemplate.parse("&aA&lB&rC&zD");
        assertEquals("ABC&zD", StyledTemplate.plainText(runs));
        assertEquals(Integer.valueOf(0x55FF55), runs.get(0).colorRgb());
        assertFalse(runs.get(0).bold());
        StyledTemplate.Run b = runs.stream().filter(r -> r.text().contains("B")).findFirst().orElseThrow();
        assertTrue(b.bold());
        assertEquals(Integer.valueOf(0x55FF55), b.colorRgb());
        StyledTemplate.Run c = runs.stream().filter(r -> r.text().startsWith("C")).findFirst().orElseThrow();
        assertTrue(c.isDefault());
        // colour codes reset formatting (legacy semantics); &r resets colour+formatting
        List<StyledTemplate.Run> reset = StyledTemplate.parse("&4&lX&2Y");
        assertTrue(reset.get(0).bold());
        StyledTemplate.Run y = reset.stream().filter(r -> r.text().contains("Y")).findFirst().orElseThrow();
        assertFalse(y.bold(), "a colour code resets bold");
        assertEquals(Integer.valueOf(0x00AA00), y.colorRgb());
        // no § literal survives; default unset colour is null
        assertFalse(StyledTemplate.plainText(StyledTemplate.parse("&bHello &rworld")).contains("§"));
        assertEquals(0x55FFFF, StyledTemplate.colorRgb('B'));
        assertEquals(0xFFAA00, StyledTemplate.colorRgb('6'));
        assertTrue(StyledTemplate.isFormatCode('l'));
        assertFalse(StyledTemplate.isFormatCode('z'));
    }

    @Test
    void subtitleAndActionbarComponentsUseRealColorRunsInAllTenLocales() {
        Config cfg = parseDefault();
        I18n i18n = new I18n(java.nio.file.Path.of("").toAbsolutePath(), cfg);
        for (String loc : I18n.BUILTIN_LOCALES) {
            for (String key : List.of("unilogin.reminder.subtitle.register", "unilogin.reminder.subtitle.login")) {
                String colored = i18n.colored(loc, key, Map.of());
                List<StyledTemplate.Run> runs = StyledTemplate.parse(colored);
                String plain = StyledTemplate.plainText(runs);
                assertFalse(plain.contains("§"), loc + " subtitle still contains literal §: " + plain);
                assertFalse(plain.contains("&"), loc + " subtitle still contains legacy & code: " + plain);
                assertFalse(plain.contains("{seconds}"), loc + " subtitle must not carry a countdown: " + plain);
                assertFalse(plain.contains("59"), loc + " subtitle must not carry seconds: " + plain);
                assertTrue(plain.contains("/register") || plain.contains("/login"), loc + " subtitle missing command: " + plain);
                assertTrue(StyledTemplate.distinctColorCount(runs) >= 2,
                        loc + " subtitle should be multi-colored, got " + StyledTemplate.distinctColorCount(runs) + " runs=" + runs);
                assertFalse(runs.stream().allMatch(StyledTemplate.Run::isDefault), loc + " subtitle has no styled run");
            }
            String barColored = i18n.colored(loc, "unilogin.reminder.actionbar", Map.of("seconds", "59", "attempts", "3"));
            List<StyledTemplate.Run> barRuns = StyledTemplate.parse(barColored);
            String barPlain = StyledTemplate.plainText(barRuns);
            assertFalse(barPlain.contains("§") || barPlain.contains("&"), loc + " actionbar has legacy codes: " + barPlain);
            assertFalse(barPlain.contains("{seconds}") || barPlain.contains("{attempts}"), loc + " actionbar placeholders not substituted: " + barPlain);
            assertTrue(barPlain.contains("59") && barPlain.contains("3"), loc + " actionbar missing seconds/attempts: " + barPlain);
            assertTrue(StyledTemplate.distinctColorCount(barRuns) >= 3,
                    loc + " actionbar should use label gray / number gold / separator dark gray, got " + barRuns);
        }
        // en_us register subtitle: command cyan+bold, args gray; command-only (no countdown)
        List<StyledTemplate.Run> reg = StyledTemplate.parse(i18n.colored("en_us", "unilogin.reminder.subtitle.register",
                Map.of()));
        assertEquals("/register <password> <confirm>", StyledTemplate.plainText(reg));
        StyledTemplate.Run cmd = reg.stream().filter(r -> r.text().contains("/register")).findFirst().orElseThrow();
        assertEquals(Integer.valueOf(0x55FFFF), cmd.colorRgb());
        assertFalse(cmd.bold(), "vanilla v2 subtitle is non-bold");
        StyledTemplate.Run args = reg.stream().filter(r -> r.text().contains("<password>")).findFirst().orElseThrow();
        assertEquals(Integer.valueOf(0xAAAAAA), args.colorRgb());
        assertFalse(args.bold());
        assertTrue(reg.stream().noneMatch(r -> r.text().matches(".*\\d+s.*")), "subtitle must not show seconds");
        // en_us login subtitle: command cyan bold + gray args
        List<StyledTemplate.Run> login = StyledTemplate.parse(i18n.colored("en_us", "unilogin.reminder.subtitle.login",
                Map.of()));
        assertEquals("/login <password>", StyledTemplate.plainText(login));
        StyledTemplate.Run lcmd = login.stream().filter(r -> r.text().contains("/login")).findFirst().orElseThrow();
        assertEquals(Integer.valueOf(0x55FFFF), lcmd.colorRgb());
        assertFalse(lcmd.bold(), "vanilla v2 subtitle is non-bold");
        // en_us actionbar: gray labels, dark-gray separator, gold+bold numbers
        List<StyledTemplate.Run> bar = StyledTemplate.parse(i18n.colored("en_us", "unilogin.reminder.actionbar",
                Map.of("seconds", "59", "attempts", "3")));
        assertEquals("Time left: 59s  ·  Attempts left: 3", StyledTemplate.plainText(bar));
        StyledTemplate.Run secs = bar.stream().filter(r -> r.text().contains("59s")).findFirst().orElseThrow();
        assertEquals(Integer.valueOf(0xFFAA00), secs.colorRgb());
        assertFalse(secs.bold(), "vanilla v2 actionbar is non-bold");
        StyledTemplate.Run att = bar.stream().filter(r -> r.text().trim().equals("3")).findFirst().orElseThrow();
        assertEquals(Integer.valueOf(0xFFAA00), att.colorRgb());
        assertFalse(att.bold(), "vanilla v2 actionbar is non-bold");
        StyledTemplate.Run sep = bar.stream().filter(r -> r.text().contains("·")).findFirst().orElseThrow();
        assertEquals(Integer.valueOf(0x555555), sep.colorRgb());
        assertTrue(bar.stream().anyMatch(r -> r.text().contains("Time left:") && Integer.valueOf(0xAAAAAA).equals(r.colorRgb())));
        assertTrue(bar.stream().anyMatch(r -> r.text().contains("Attempts left:") && Integer.valueOf(0xAAAAAA).equals(r.colorRgb())));
        // late locale refresh policy (task-71): only active unauthenticated title CHAT episodes refresh
        assertTrue(ReminderStyle.refreshTitleOnLocaleChange(true, true, true, true, true, true));
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(false, true, true, true, true, true));
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, false, true, true, true, true));
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, true, false, true, true, true));
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, true, true, false, true, true));
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, true, true, true, false, true));
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, true, true, true, true, false));
    }
}
