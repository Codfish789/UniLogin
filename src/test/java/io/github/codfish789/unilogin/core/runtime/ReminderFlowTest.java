package io.github.codfish789.unilogin.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.storage.Storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * UX_STANDARD 2026-12-25 runtime regression: persistent gradient title stays, the subtitle is
 * command-only, and the actionbar (overlay) carries "Time left: Ns · Attempts left: N" for both
 * the vanilla / no-ClientHello path and the CHAT client path; attempts reflect the real server
 * value 3->2->1 and the third wrong /login still KICKs 25 + disconnects; auth/GUI/interval=0
 * clear title+actionbar; /logout restarts them.
 */
class ReminderFlowTest {
    @TempDir
    Path tmp;

    private Storage storage;
    private AuthManager manager;
    private AuditLog audit;
    private AuthFlowTest.FakeBridge bridge;
    private final String name = "ReminderUser";
    private final UUID uuid = UUID.fromString(AuthManager.offlineUuid("ReminderUser"));
    private final String password = "E2ePass!2345";

    private Config build(String display, int interval, int graceTicks, boolean logoutEnabled, String dbName) {
        Config d = Config.defaults();
        Config.ProtocolCfg proto = new Config.ProtocolCfg(60000, graceTicks, d.protocol.authTimeoutSeconds, 0,
                d.protocol.maxInFlightPerPlayer, d.protocol.maxInboundMessageBytes, d.protocol.maxUsernameBytes,
                d.protocol.guiReopenCooldownMs, interval, display, d.protocol.isolationMode);
        Config.Commands cmds = new Config.Commands(d.commands.aliases, new Config.Toggle(false),
                d.commands.changepassword, new Config.Toggle(logoutEnabled), d.commands.adminOpLevel,
                d.commands.preAuthWhitelist, d.commands.confirmTimeoutSeconds, d.commands.purge);
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(tmp.resolve(dbName).toString(), 5000, "NORMAL", 1000),
                d.storage.h2, d.storage.jdbc, d.storage.pool, d.storage.writeQueue, 10000, 24, d.storage.reconnect);
        return new Config(d.language, proto, d.threads, d.logging, d.security, d.auth, d.lan, d.premium,
                d.registration, d.bans, d.session, d.proxy, d.protection, d.ui, cmds, d.audit, st);
    }

    private void start(Config config) throws Exception {
        storage = new Storage(config, tmp);
        storage.open();
        audit = new AuditLog(tmp, true, "logs/unilogin-audit.log", "NONE", 20, 30);
        bridge = new AuthFlowTest.FakeBridge(uuid, name);
        manager = new AuthManager(config, tmp.resolve("config.json"), tmp, new I18n("en_us", tmp, null), audit,
                storage, bridge);
    }

    private void stop() {
        if (manager != null) {
            manager.kickAllUnauthenticatedForShutdown();
            manager.shutdown();
            manager.closeAudit();
            manager = null;
        }
        if (storage != null) {
            storage.close();
            storage = null;
        }
    }

    @AfterEach
    void tearDown() {
        stop();
    }

    private void pumpUntil(BooleanSupplier condition, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            Runnable r;
            while ((r = bridge.main.poll()) != null) {
                r.run();
            }
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("timed out waiting for condition");
    }

    private void pumpFor(long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            Runnable r;
            while ((r = bridge.main.poll()) != null) {
                r.run();
            }
            Thread.sleep(10);
        }
    }

    private List<AuthFlowTest.Sent> frames(int type) {
        List<AuthFlowTest.Sent> out = new ArrayList<>();
        for (AuthFlowTest.Sent s : bridge.sent) {
            if (s.type == type) {
                out.add(s);
            }
        }
        return out;
    }

    private Messages.Challenge lastChallenge() throws Exception {
        List<AuthFlowTest.Sent> f = frames(Protocol.S2C_AUTH_CHALLENGE);
        assertFalse(f.isEmpty(), "expected a Challenge frame");
        return ProtocolCodec.parseChallenge(f.get(f.size() - 1).frame);
    }

    private boolean chatContains(String needle) {
        for (String c : bridge.chats) {
            if (I18n.stripFormatting(c).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static int parseSeconds(String plainActionbar) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Time left: (\\d+)s").matcher(plainActionbar);
        assertTrue(m.find(), "no English countdown in actionbar: " + plainActionbar);
        return Integer.parseInt(m.group(1));
    }

    private static int parseAttempts(String plainActionbar) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Attempts left: (\\d+)").matcher(plainActionbar);
        assertTrue(m.find(), "no English attempts in actionbar: " + plainActionbar);
        return Integer.parseInt(m.group(1));
    }

    private String lastActionbarPlain() {
        assertFalse(bridge.reminderActionbars.isEmpty(), "expected at least one actionbar");
        return I18n.stripFormatting(bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1));
    }

    // ------------------------------------------------------------------ tests

    @Test
    void vanillaNoHelloGetsPersistentTitleCommandOnlySubtitleAndActionbar() throws Exception {
        start(build("title", 10, 0, true, "reminder-nohello.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        // Deliberately never send ClientHello: after the grace the next tick must send the single
        // short Register-only chat guide and start the persistent title + actionbar for vanilla.
        manager.tick();
        pumpUntil(() -> bridge.reminderTitles.size() == 1, 3000);

        assertEquals("Register", bridge.reminderTitles.get(0));
        String sub = bridge.reminderSubtitles.get(0);
        assertFalse(sub.contains("{seconds}"), "subtitle must not contain the countdown: " + sub);
        assertFalse(sub.contains("\u00b7"), "subtitle must be command-only: " + sub);
        assertEquals("/register <password> <confirm>", I18n.stripFormatting(sub));

        assertEquals(1, bridge.reminderActionbars.size(), "initial actionbar is sent together with the title");
        String bar1 = lastActionbarPlain();
        assertEquals(3, parseAttempts(bar1), "actionbar shows the server-provided attempt budget: " + bar1);
        int sec1 = parseSeconds(bar1);
        assertTrue(sec1 >= 50 && sec1 <= 60, "countdown comes from the real authDeadline: " + bar1);

        long guides = bridge.chats.stream()
                .filter(c -> I18n.stripFormatting(c).contains("Not registered")).count();
        assertEquals(1, guides, "exactly one initial short chat guide");
        assertTrue(bridge.chats.stream().noneMatch(c -> I18n.stripFormatting(c).contains("/login")),
                "unregistered vanilla guide/reminder must not mention /login: " + bridge.chats);

        // Per-second actionbar refresh: only the actionbar is re-sent; the title is not.
        Thread.sleep(1150);
        manager.tick();
        assertEquals(1, bridge.reminderTitles.size(), "per-second refresh must not re-send the title");
        assertTrue(bridge.reminderActionbars.size() >= 2, "actionbar refreshed after 1s");
        String bar2 = lastActionbarPlain();
        int sec2 = parseSeconds(bar2);
        assertTrue(sec2 < sec1 && sec1 - sec2 <= 3, "countdown must decrease: " + sec1 + " -> " + sec2);
        assertEquals(3, parseAttempts(bar2));

        // Register via chat: successful auth clears the title and the actionbar.
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertTrue(bridge.reminderClears.get() >= 1, "auth success must clear title + actionbar");
        int barsAfterAuth = bridge.reminderActionbars.size();
        int titlesAfterAuth = bridge.reminderTitles.size();
        Thread.sleep(1100);
        manager.tick();
        assertEquals(titlesAfterAuth, bridge.reminderTitles.size(), "no title after authentication");
        assertEquals(barsAfterAuth, bridge.reminderActionbars.size(), "no actionbar after authentication");
    }

    @Test
    void chatHelloShowsRealAttempts3to2to1ThenKick25AndLogoutRestarts() throws Exception {
        start(build("title", 10, 0, true, "reminder-attempts.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> bridge.reminderTitles.size() == 1, 3000);
        assertEquals("Register", bridge.reminderTitles.get(0));
        assertEquals("/register <password> <confirm>", I18n.stripFormatting(bridge.reminderSubtitles.get(0)));
        assertEquals(3, parseAttempts(lastActionbarPlain()), "Register form also shows the server attempt budget");

        // Register and log out: /logout restarts the persistent Login title + actionbar with 3.
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertTrue(bridge.reminderClears.get() >= 1, "auth success clears title + actionbar");
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> bridge.reminderTitles.size() == 2, 5000);
        assertEquals("Login", bridge.reminderTitles.get(1));
        assertEquals("/login <password>", I18n.stripFormatting(bridge.reminderSubtitles.get(1)));
        assertEquals(3, parseAttempts(lastActionbarPlain()), "/logout resets the attempt budget to 3");
        assertTrue(bridge.chats.stream().anyMatch(c -> I18n.stripFormatting(c).contains("Logged out")),
                "single short logout line expected: " + bridge.chats);

        // Wrong #1: real attempts 3 -> 2 is pushed to the actionbar immediately.
        bridge.chats.clear();
        int clearsBeforeWrong = bridge.reminderClears.get();
        manager.handleSelfCommand(uuid, "login", "WrongPass!2345");
        pumpUntil(() -> chatContains("Incorrect password"), 15000);
        pumpUntil(() -> parseAttemptsOrZero(lastActionbarPlain()) == 2, 3000);
        assertEquals(2, parseAttempts(lastActionbarPlain()), "first wrong /login => Attempts left: 2");
        assertTrue(bridge.disconnects.isEmpty(), "still connected after failure #1");

        // Wrong #2: 2 -> 1.
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "login", "WrongPass!2345");
        pumpUntil(() -> chatContains("Incorrect password"), 15000);
        pumpUntil(() -> parseAttemptsOrZero(lastActionbarPlain()) == 1, 3000);
        assertEquals(1, parseAttempts(lastActionbarPlain()), "second wrong /login => Attempts left: 1");
        assertTrue(bridge.disconnects.isEmpty(), "still connected after failure #2");
        assertTrue(frames(Protocol.S2C_KICK).isEmpty(), "no KICK before the third failure");

        // Wrong #3: KICK 25 ERR_TOO_MANY_ATTEMPTS + exactly one disconnect, title/actionbar cleared.
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "login", "WrongPass!2345");
        pumpUntil(() -> !frames(Protocol.S2C_KICK).isEmpty() && !bridge.disconnects.isEmpty(), 15000);
        List<AuthFlowTest.Sent> kicks = frames(Protocol.S2C_KICK);
        Messages.Kick kick = ProtocolCodec.parseKick(kicks.get(kicks.size() - 1).frame);
        assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS, kick.reason, "third wrong chat /login must emit KICK 25");
        assertEquals(1, bridge.disconnects.size(), "third wrong chat /login disconnects exactly once");
        assertTrue(bridge.reminderClears.get() > clearsBeforeWrong, "kick must clear title + actionbar");
        assertFalse(manager.isAuthenticated(uuid));
        int titlesAfterKick = bridge.reminderTitles.size();
        int barsAfterKick = bridge.reminderActionbars.size();
        Thread.sleep(1100);
        manager.tick();
        assertEquals(titlesAfterKick, bridge.reminderTitles.size(), "no title after the kick");
        assertEquals(barsAfterKick, bridge.reminderActionbars.size(), "no actionbar after the kick");
        for (String c : bridge.chats) {
            assertFalse(c.contains("WrongPass!2345"), "chat feedback must never echo the attempted password");
        }
    }

    private static int parseAttemptsOrZero(String plain) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Attempts left: (\\d+)").matcher(plain);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    @Test
    void displayChatRemainsSingleLineNoTitleAndIntervalZeroOnlyGuides() throws Exception {
        start(build("chat", 1, 0, true, "reminder-chat.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        manager.tick();
        pumpUntil(() -> bridge.chats.size() == 1, 3000);
        assertTrue(bridge.reminderTitles.isEmpty() && bridge.reminderActionbars.isEmpty(),
                "display=chat must not send title/actionbar");
        assertTrue(I18n.stripFormatting(bridge.chats.get(0)).contains("/register"));
        assertFalse(I18n.stripFormatting(bridge.chats.get(0)).contains("/login"));

        Thread.sleep(1150);
        manager.tick();
        pumpUntil(() -> bridge.chats.size() >= 2, 3000);
        String reminder = I18n.stripFormatting(bridge.chats.get(bridge.chats.size() - 1));
        assertTrue(reminder.contains("/register <password> <confirm>"), "chat reminder short line: " + reminder);
        assertTrue(reminder.contains("s left)"), "chat reminder keeps its short countdown: " + reminder);
        assertTrue(bridge.reminderTitles.isEmpty() && bridge.reminderActionbars.isEmpty(),
                "display=chat never sends title/actionbar");

        // interval=0: only the initial guide, no periodic chat reminder, no title/actionbar.
        stop();
        start(build("title", 0, 0, true, "reminder-zero.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        manager.tick();
        pumpUntil(() -> bridge.chats.size() == 1, 3000);
        int guideCount = bridge.chats.size();
        Thread.sleep(1150);
        manager.tick();
        pumpFor(150);
        assertEquals(guideCount, bridge.chats.size(), "interval=0 sends only the initial guide");
        assertTrue(bridge.reminderTitles.isEmpty() && bridge.reminderActionbars.isEmpty(),
                "interval=0 sends no title/actionbar");
    }

    /**
     * Lead clarification 2026-12-25: a late ClientSettings / language change must refresh the
     * title AND the subtitle AND the actionbar in the new locale together (not only the actionbar).
     * Applies to the vanilla / no-ClientHello path too; no-op for the same locale and after auth.
     */
    @Test
    void lateClientSettingsRefreshTitleSubtitleAndActionbarTogether() throws Exception {
        start(build("title", 10, 0, true, "reminder-locale.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        manager.tick(); // no ClientHello: vanilla path with grace 0
        pumpUntil(() -> bridge.reminderTitles.size() == 1, 3000);
        assertEquals("Register", bridge.reminderTitles.get(0));

        // Late ClientSettings: the server player's language changes en_us -> zh_CN.
        manager.onLocaleUpdate(uuid, "zh_CN");
        assertEquals(2, bridge.reminderTitles.size(), "locale change must re-send the title");
        assertEquals("注册", bridge.reminderTitles.get(1), "title is localized on refresh");
        String sub = I18n.stripFormatting(bridge.reminderSubtitles.get(1));
        assertTrue(sub.startsWith("/register"), "subtitle command re-sent: " + sub);
        assertTrue(sub.contains("确认密码"), "subtitle refreshed to the new locale, not just actionbar: " + sub);
        String bar = I18n.stripFormatting(bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1));
        assertTrue(bar.contains("剩余时间") && bar.contains("剩余次数") && !bar.contains("尝试次数"),
                "actionbar refreshed to the new locale (UX_STANDARD: 剩余次数): " + bar);
        assertTrue(bar.contains("3"), "attempts still shown: " + bar);

        int titles = bridge.reminderTitles.size();
        int bars = bridge.reminderActionbars.size();
        manager.onLocaleUpdate(uuid, "zh_cn"); // same effective locale: no-op
        assertEquals(titles, bridge.reminderTitles.size(), "unchanged locale must not re-send title");
        assertEquals(bars, bridge.reminderActionbars.size(), "unchanged locale must not re-send actionbar");

        // Switch back to en_us: title, subtitle and actionbar all change again in one refresh.
        manager.onLocaleUpdate(uuid, "en_us");
        assertEquals(titles + 1, bridge.reminderTitles.size(), "title re-sent on second locale change");
        assertEquals("Register", bridge.reminderTitles.get(titles));
        assertEquals("/register <password> <confirm>", I18n.stripFormatting(bridge.reminderSubtitles.get(titles)));
        String enBar = I18n.stripFormatting(bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1));
        assertTrue(enBar.contains("Time left:") && enBar.contains("Attempts left: 3"), enBar);
        assertEquals(bars + 1, bridge.reminderActionbars.size(), "exactly one refreshed actionbar");

        // After authentication a locale update must not bring the title/actionbar back.
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        int titlesAfterAuth = bridge.reminderTitles.size();
        int barsAfterAuth = bridge.reminderActionbars.size();
        manager.onLocaleUpdate(uuid, "ja_jp");
        assertEquals(titlesAfterAuth, bridge.reminderTitles.size(), "no title refresh after authentication");
        assertEquals(barsAfterAuth, bridge.reminderActionbars.size(), "no actionbar refresh after authentication");
    }
}
