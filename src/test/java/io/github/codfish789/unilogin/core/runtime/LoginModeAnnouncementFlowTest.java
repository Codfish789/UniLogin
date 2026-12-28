package io.github.codfish789.unilogin.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import io.github.codfish789.unilogin.core.storage.Storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * LOGIN_MODE §3.1 (2026-12-28): forced-CHAT serverAnnouncement is delivered as a chat line once
 * per connection immediately before the first chat guide (showChat=true, including custom
 * chatText); showChat=false sends neither; periodic reminders, /logout reauth and /unregister
 * relock do not repeat it; AUTO and protocol-mismatch (incompatible) legacy sessions keep the
 * legacy behaviour (Challenge.welcome / legacy lines only, no forced-CHAT announcement chat line).
 */
class LoginModeAnnouncementFlowTest {
    private static final String MARK = "Server news for ";

    @TempDir
    Path tmp;

    private Storage storage;
    private AuthManager manager;
    private AuditLog audit;
    private AuthFlowTest.FakeBridge bridge;
    private final String name = "AnnounceUser";
    private final UUID uuid = UUID.fromString(AuthManager.offlineUuid("AnnounceUser"));
    private final String password = "E2ePass!2345";

    private Config build(String loginMode, boolean showTitle, boolean showChat, String chatText,
                         String announcement, int interval, boolean unregisterEnabled, String dbName) {
        Config d = Config.defaults();
        Config.ProtocolCfg proto = new Config.ProtocolCfg(60000, 0, d.protocol.authTimeoutSeconds, 0,
                d.protocol.maxInFlightPerPlayer, d.protocol.maxInboundMessageBytes, d.protocol.maxUsernameBytes,
                d.protocol.guiReopenCooldownMs, interval, d.protocol.chatReminderDisplay, d.protocol.isolationMode);
        Config.Language lang = new Config.Language(d.language.defaultLocale, d.language.useClientLocale,
                d.language.customLangDirectory, announcement);
        Config.Ui ui = new Config.Ui(d.ui.defaultUiMode, loginMode,
                new Config.ChatLogin(showTitle, showChat, "", chatText));
        Config.Commands cmds = new Config.Commands(d.commands.aliases, new Config.Toggle(unregisterEnabled),
                d.commands.changepassword, new Config.Toggle(true), d.commands.adminOpLevel,
                d.commands.preAuthWhitelist, d.commands.confirmTimeoutSeconds, d.commands.purge);
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(tmp.resolve(dbName).toString(), 5000, "NORMAL", 1000),
                d.storage.h2, d.storage.jdbc, d.storage.pool, d.storage.writeQueue, 10000, 24, d.storage.reconnect);
        return new Config(lang, proto, d.threads, d.logging, d.security, d.auth, d.lan, d.premium,
                d.registration, d.bans, d.session, d.proxy, d.protection, ui, cmds, d.audit, st);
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

    private static String plain(String s) {
        return I18n.stripFormatting(s);
    }

    private String chatPlain(int i) {
        return plain(bridge.chats.get(i));
    }

    private boolean chatContains(String needle) {
        for (String c : bridge.chats) {
            if (plain(c).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private long announcements() {
        return bridge.chats.stream().filter(c -> plain(c).contains(MARK)).count();
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        int i = 0;
        while ((i = haystack.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    // ------------------------------------------------------------------ tests

    @Test
    void forcedChatShowChatSendsAnnouncementOnceBeforeGuideAndNotOnReminder() throws Exception {
        start(build("CHAT", true, true, "", "&e" + MARK + "{player}! &6Read &r{prefix}the rules.", 1, false,
                "lm-ann-chat.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        Messages.Challenge ch = lastChallenge();
        assertTrue(ch.welcome.contains(MARK + name),
                "showChat=true keeps the Challenge.welcome announcement: " + ch.welcome);

        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> bridge.chats.size() >= 2, 3000);

        String first = chatPlain(0);
        assertTrue(first.startsWith("[UniLogin]"), "announcement carries the standard chat prefix: " + first);
        assertEquals(1, count(first, "[UniLogin]"), "standard prefix is not duplicated: " + first);
        assertTrue(first.contains(MARK + name + "! Read the rules."),
                "announcement has {player} replaced, {prefix} emptied and & codes stripped for plain text: " + first);
        assertFalse(first.contains("{player}") || first.contains("{prefix}"), "no raw placeholders: " + first);
        String rawFirst = bridge.chats.get(0);
        assertTrue(rawFirst.contains("&e" + MARK) && rawFirst.contains("&6Read"),
                "& colour codes are preserved for the bridge to render: " + rawFirst);
        String second = chatPlain(1);
        assertTrue(second.contains("/register"), "second chat line is the first register guide: " + second);
        assertFalse(second.contains(MARK), "announcement is not repeated in the guide line: " + second);
        assertEquals(1, announcements(), "announcement sent exactly once, before the guide");

        Thread.sleep(1150);
        manager.tick();
        pumpUntil(() -> bridge.chats.size() >= 3, 3000);
        assertTrue(chatPlain(bridge.chats.size() - 1).contains("left"),
                "expected a periodic reminder line: " + chatPlain(bridge.chats.size() - 1));
        assertEquals(1, announcements(), "periodic reminder must not repeat the announcement");
    }

    @Test
    void forcedChatShowChatFalseSendsNoAnnouncementOrGuide() throws Exception {
        start(build("CHAT", true, false, "", "&e" + MARK + "{player}!", 1, false, "lm-ann-off.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        assertEquals("", lastChallenge().welcome,
                "forced CHAT + showChat=false empties Challenge.welcome as well");

        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpFor(250);
        assertTrue(bridge.chats.isEmpty(), "showChat=false: no guide and no announcement: " + bridge.chats);
        Thread.sleep(1150);
        manager.tick();
        pumpFor(250);
        assertTrue(bridge.chats.isEmpty(), "showChat=false: no periodic chat reminder either: " + bridge.chats);
    }

    @Test
    void forcedChatCustomChatTextStillGetsAnnouncementFirstAndReminderDoesNotRepeat() throws Exception {
        start(build("CHAT", true, true, "&aCustom login {player} ({seconds}s, {attempts} left)",
                "&e" + MARK + "{player}! &r{prefix}", 1, false, "lm-ann-custom.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        assertTrue(lastChallenge().welcome.contains(MARK + name),
                "showChat=true keeps the Challenge.welcome announcement");

        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> bridge.chats.size() >= 2, 3000);
        assertTrue(chatPlain(0).contains(MARK + name + "!"), "announcement is the first chat line: " + chatPlain(0));
        assertTrue(chatPlain(1).contains("Custom login " + name),
                "custom chatText guide follows the announcement: " + chatPlain(1));
        assertFalse(chatPlain(1).contains(MARK),
                "custom chatText does not swallow or repeat the announcement: " + chatPlain(1));
        assertEquals(1, announcements(), "announcement sent exactly once before the custom guide");

        Thread.sleep(1150);
        manager.tick();
        pumpUntil(() -> bridge.chats.size() >= 3, 3000);
        assertTrue(chatPlain(bridge.chats.size() - 1).contains("Custom login " + name),
                "periodic custom reminder follows: " + chatPlain(bridge.chats.size() - 1));
        assertEquals(1, announcements(), "custom periodic reminder must not repeat the announcement");
    }

    @Test
    void forcedChatLogoutAndUnregisterRelockDoNotRepeatAnnouncement() throws Exception {
        start(build("CHAT", true, true, "", "&e" + MARK + "{player}!", 0, true, "lm-ann-relock.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> bridge.chats.size() >= 2, 3000);
        assertEquals(1, announcements(), "initial announcement before the register guide");
        assertTrue(chatPlain(1).contains("/register"), "initial register guide present");

        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        bridge.chats.clear();

        // /logout: one logout line, no extra guide and no repeated announcement.
        Thread.sleep(820);
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED, 8000);
        pumpFor(250);
        assertTrue(chatContains("Logged out"), "logout feedback line expected: " + bridge.chats);
        assertEquals(0, announcements(), "/logout reauth must not repeat the announcement: " + bridge.chats);
        assertEquals(1, bridge.chats.size(),
                "/logout emits only the single logout line (its legacy clickable button is command feedback, not a guide): "
                        + bridge.chats);
        assertFalse(chatContains("Not registered") || chatContains("Please log in"),
                "/logout sends no extra first guide: " + bridge.chats);

        // /unregister relock: the register guide is re-sent, the announcement is not repeated.
        Thread.sleep(820);
        manager.handleSelfCommand(uuid, "login", password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        Thread.sleep(820);
        bridge.chats.clear();
        int challengesBefore = frames(Protocol.S2C_AUTH_CHALLENGE).size();
        manager.handleSelfCommand(uuid, "unregister", password);
        pumpUntil(() -> chatContains("account has been deleted"), 15000);
        pumpUntil(() -> frames(Protocol.S2C_AUTH_CHALLENGE).size() > challengesBefore, 8000);
        pumpUntil(() -> chatContains("/register"), 3000);
        assertEquals(0, announcements(), "/unregister relock must not repeat the announcement: " + bridge.chats);
        assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
    }

    @Test
    void autoAndProtocolMismatchLegacyKeepNoForcedAnnouncementChatLine() throws Exception {
        // AUTO + CHAT hello: legacy guide only; Challenge.welcome keeps the announcement projection.
        start(build("AUTO", true, true, "", "&e" + MARK + "{player}!", 0, false, "lm-ann-auto.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        assertTrue(lastChallenge().welcome.contains(MARK + name),
                "AUTO keeps the legacy Challenge.welcome announcement: " + lastChallenge().welcome);
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> !bridge.chats.isEmpty(), 3000);
        assertTrue(chatPlain(0).contains("/register"), "AUTO + CHAT keeps the legacy guide: " + chatPlain(0));
        assertEquals(0, announcements(), "AUTO never adds the forced-CHAT announcement chat line: " + bridge.chats);
        stop();

        // Protocol mismatch (incompatible): legacy protocolMismatch line + legacy guide, no announcement.
        start(build("CHAT", true, true, "", "&e" + MARK + "{player}!", 0, false, "lm-ann-incompat.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        byte[] wrongVersion = ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0");
        wrongVersion[4] ^= 0x7F;
        wrongVersion[5] ^= 0x7F;
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO, wrongVersion);
        pumpUntil(() -> chatContains("not compatible"), 3000);
        pumpFor(200);
        assertEquals(1, bridge.chats.size(),
                "incompatible legacy session gets only its protocolMismatch line (sendGuide skips incompatible): "
                        + bridge.chats);
        assertTrue(chatPlain(0).contains("not compatible"), "protocol mismatch feedback expected: " + chatPlain(0));
        assertEquals(0, announcements(),
                "incompatible legacy session must not get the forced-CHAT announcement chat line: " + bridge.chats);
        Thread.sleep(1150);
        manager.tick();
        pumpFor(250);
        assertEquals(0, announcements(), "incompatible legacy tick keeps no forced-CHAT announcement");
    }

    @Test
    void announcementAlreadyCarryingStandardPrefixIsNotDoubled() throws Exception {
        start(build("CHAT", true, true, "", "&8[&bUniLogin&8]&r &eNews for {player}.", 0, false,
                "lm-ann-prefixed.db"));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty(), 8000);
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> bridge.chats.size() >= 2, 3000);
        String first = chatPlain(0);
        assertEquals(1, count(first, "[UniLogin]"), "pre-prefixed announcement must not double [UniLogin]: " + first);
        assertTrue(first.contains("News for " + name + "."), "announcement body rendered: " + first);
    }
}
