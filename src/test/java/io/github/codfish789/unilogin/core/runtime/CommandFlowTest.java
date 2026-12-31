package io.github.codfish789.unilogin.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.event.UniLoginAuthSuccessEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEvent;
import io.github.codfish789.unilogin.api.event.UniLoginRegisterEvent;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.config.ConfigLoader;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.password.PasswordHasher;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.storage.Account;
import io.github.codfish789.unilogin.core.storage.Storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Chat-command path and admin-command tests on the real AuthManager state machine: no-client
 * /register → /login → /changepassword → /logout → /login → /unregister, /login gui re-open +
 * cooldown, console /unilogin register|info|changepassword|unban|binduuid|migrate|purge|reload,
 * permission denial, audit content, and the Challenge title/welcome projection contract.
 */
class CommandFlowTest {
    @TempDir
    Path tmp;

    private Storage storage;
    private AuthManager manager;
    private AuditLog audit;
    private AuthFlowTest.FakeBridge bridge;
    private Config cfg;
    private final List<UniLoginEvent> events = new ArrayList<>();
    private final String name = "CmdUser";
    private final UUID uuid = UUID.fromString(AuthManager.offlineUuid("CmdUser"));
    private final String password = "E2ePass!2345";
    private final String newPassword = "NewPass!6789";
    private I18n i18n;

    private Config build(String announcement, boolean logoutEnabled, boolean unregisterEnabled) {
        Config d = Config.defaults();
        Config.Language lang = new Config.Language(d.language.defaultLocale, d.language.useClientLocale,
                d.language.customLangDirectory, announcement);
        Config.Commands cmds = new Config.Commands(d.commands.aliases, new Config.Toggle(unregisterEnabled),
                d.commands.changepassword, new Config.Toggle(logoutEnabled), d.commands.adminOpLevel,
                d.commands.preAuthWhitelist, d.commands.confirmTimeoutSeconds, d.commands.purge);
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(tmp.resolve("commands.db").toString(), 5000, "NORMAL", 1000),
                d.storage.h2, d.storage.jdbc, d.storage.pool, d.storage.writeQueue, 10000, 24, d.storage.reconnect);
        return new Config(lang, d.protocol, d.threads, d.logging, d.security, d.auth, d.lan, d.premium,
                d.registration, d.bans, d.session, d.proxy, d.protection, d.ui, cmds, d.audit, st);
    }

    private void start(Config config, String playerName) throws Exception {
        cfg = config;
        i18n = new I18n("en_US".equals(config.language.defaultLocale) ? "en_us" : config.language.defaultLocale, tmp, null);
        storage = new Storage(cfg, tmp);
        storage.open();
        audit = new AuditLog(tmp, true, "logs/unilogin-audit.log", "NONE", 20, 30);
        bridge = new AuthFlowTest.FakeBridge(uuid, playerName);
        manager = new AuthManager(cfg, tmp.resolve("config.json"), tmp, i18n, audit, storage, bridge);
        manager.addEventListener(events::add);
    }

    @AfterEach
    void tearDown() {
        if (manager != null) {
            manager.kickAllUnauthenticatedForShutdown();
            manager.shutdown();
            manager.closeAudit();
        }
        if (storage != null) {
            storage.close();
        }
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

    private void drain() {
        Runnable r;
        while ((r = bridge.main.poll()) != null) {
            r.run();
        }
    }

    private List<AuthFlowTest.Sent> frames(int type, int fromIndex) {
        List<AuthFlowTest.Sent> out = new ArrayList<>();
        for (int i = fromIndex; i < bridge.sent.size(); i++) {
            if (bridge.sent.get(i).type == type) {
                out.add(bridge.sent.get(i));
            }
        }
        return out;
    }

    private Messages.Challenge lastChallenge(int fromIndex) throws Exception {
        List<AuthFlowTest.Sent> f = frames(Protocol.S2C_AUTH_CHALLENGE, fromIndex);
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

    /** Asserts a success/feedback message is prefixed and no literal placeholders leak anywhere. */
    private void assertPrefixed(String needle) {
        String found = null;
        for (String c : bridge.chats) {
            String plain = I18n.stripFormatting(c);
            assertFalse(c.contains("{prefix}") || c.contains("{guiButton}") || c.contains("{attempts}"),
                    "unresolved placeholder leaked: " + c);
            if (plain.contains(needle)) {
                found = plain;
            }
        }
        assertNotNull(found, "missing chat feedback containing: " + needle);
        assertTrue(found.startsWith("[UniLogin]"), "feedback must start with the localized prefix: " + found);
    }

    private void sayHelloChat() throws Exception {
        int from = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> !frames(Protocol.S2C_MODE_STATE, from).isEmpty(), 3000);
    }

    private String auditText() throws Exception {
        long until = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < until) {
            if (Files.exists(tmp.resolve("logs/unilogin-audit.log"))) {
                String t = Files.readString(tmp.resolve("logs/unilogin-audit.log"));
                if (t.endsWith("\n")) {
                    return t;
                }
            }
            Thread.sleep(30);
        }
        return "";
    }

    @Test
    void welcomeProjectionFollowsContract() {
        assertEquals("", AuthManager.plainAnnouncementProjection(null, "P"));
        assertEquals("", AuthManager.plainAnnouncementProjection("", "P"));
        assertEquals("Hello P!\nWelcome", AuthManager.plainAnnouncementProjection("&eHello {player}!\n&bWelcome", "P"));
        assertEquals("A &z B C P", AuthManager.plainAnnouncementProjection("A &z B &aC {player}", "P"));
        String longAnn = "x".repeat(600);
        String projected = AuthManager.plainAnnouncementProjection(longAnn, "P");
        assertEquals(512, projected.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, "welcome truncated to <=512 UTF-8 bytes");
        // multi-byte code points are never split
        String cjk = "欢".repeat(300);
        String p2 = AuthManager.plainAnnouncementProjection(cjk, "P");
        assertTrue(p2.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 512);
        assertEquals(0, p2.length() % 1);
        assertEquals(cjk.substring(0, p2.length()), p2);
    }

    @Test
    void chatCommandLifecycleRegisterLoginChangeLogoutUnregister() throws Exception {
        start(build("&eHello {player}!\n&bWelcome", true, true), name);
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty(), 8000);
        Messages.Challenge ch = lastChallenge(from);
        assertEquals("UniLogin", ch.title, "title = unilogin.gui.title plain projection");
        assertEquals("Hello CmdUser!\nWelcome", ch.welcome, "welcome = serverAnnouncement projection");
        assertEquals(369 + ch.welcome.getBytes(java.nio.charset.StandardCharsets.UTF_8).length,
                frames(Protocol.S2C_AUTH_CHALLENGE, from).get(0).frame.length, "challenge appFrameLen formula");
        sayHelloChat();
        // UX_STANDARD §3: on the Register form the CHAT guide is the single short /register line,
        // never a /login instruction (and no Window login button).
        assertTrue(bridge.chats.stream().anyMatch(c -> I18n.stripFormatting(c).startsWith("[UniLogin]")
                && I18n.stripFormatting(c).contains("Not registered. Use /register <password> <confirm>")),
                "one short register guide is sent after valid ClientHello(CHAT); chats=" + bridge.chats);
        assertFalse(bridge.chats.stream().anyMatch(c -> I18n.stripFormatting(c).contains("Please log in")),
                "register form must not be guided to /login");
        // Switch the unauthenticated compatible client to GUI mode (/login gui) so that the later
        // /logout relock must re-open the LOGIN form via MODE_STATE(REAUTH) + OPEN_GUI(REAUTH).
        manager.handleSelfCommand(uuid, "login", "gui");
        pumpFor(200);
        assertTrue(bridge.sent.stream().anyMatch(s -> s.type == Protocol.S2C_OPEN_GUI), "/login gui opens the GUI");

        // /login on unknown account -> localized failure, still locked, guide for registration.
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "login", password);
        pumpUntil(() -> chatContains("not registered"), 8000);
        assertFalse(manager.isAuthenticated(uuid));
        assertTrue(Storage.now(storage.findByName("cmduser")).isEmpty());

        // /register <pw> <confirm> after the 750ms submit cooldown.
        Thread.sleep(820);
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertPrefixed("Registration successful");
        Account acc = Storage.now(storage.findByName("cmduser")).orElseThrow();
        assertEquals("OFFLINE", acc.authSource);
        assertTrue(acc.passwordHash.startsWith("$unilogin$bcrypt-sha256$12$"));
        assertTrue(PasswordHasher.verify(password.getBytes(java.nio.charset.StandardCharsets.UTF_8), acc.passwordHash));
        boolean regEvent = false;
        boolean pwSuccess = false;
        for (UniLoginEvent e : events) {
            if (e instanceof UniLoginRegisterEvent && ((UniLoginRegisterEvent) e).getTrigger()
                    == io.github.codfish789.unilogin.api.RegistrationTrigger.SELF_REGISTER) {
                regEvent = true;
            }
            if (e instanceof UniLoginAuthSuccessEvent
                    && ((UniLoginAuthSuccessEvent) e).getAuthMethod() == io.github.codfish789.unilogin.api.AuthMethod.PASSWORD) {
                pwSuccess = true;
            }
        }
        assertTrue(regEvent, "self registration fires Register(SELF_REGISTER)");
        assertTrue(pwSuccess, "auto-login after /register fires AuthSuccess(PASSWORD)");

        // /changepassword <old> <new>: old stops working immediately, player stays authenticated.
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "changepassword", password + " " + newPassword);
        pumpUntil(() -> chatContains("Password changed"), 15000);
        assertPrefixed("Password changed");
        Account changed = Storage.now(storage.findByName("cmduser")).orElseThrow();
        assertTrue(PasswordHasher.verify(newPassword.getBytes(java.nio.charset.StandardCharsets.UTF_8), changed.passwordHash));
        assertFalse(PasswordHasher.verify(password.getBytes(java.nio.charset.StandardCharsets.UTF_8), changed.passwordHash));
        assertEquals(AuthState.AUTHENTICATED, manager.getAuthState(uuid), "self password change keeps the player logged in");

        // /logout: fresh locked episode with a new Challenge; session epoch revoked.
        int beforeLogout = bridge.sent.size();
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && !frames(Protocol.S2C_AUTH_CHALLENGE, beforeLogout).isEmpty(), 10000);
        // UX_STANDARD §3: GUI-mode /logout emits NO chat line (GUI reopens directly).
        assertFalse(bridge.chats.stream().anyMatch(c -> I18n.stripFormatting(c).contains("Logged out")),
                "GUI-mode /logout must not add a chat line");
        Messages.Challenge chAfterLogout = lastChallenge(beforeLogout);
        assertFalse(java.util.Arrays.equals(ch.nonce, chAfterLogout.nonce), "a fresh nonce is issued for the new episode");
        // Compatible client was in GUI mode (via /login gui): relock must re-open the LOGIN form with
        // ModeState(GUI, guiOpen=1, reason=5 REAUTH) + OpenGui(LOGIN, reason=3 REAUTH), not a chat guide.
        pumpUntil(() -> !frames(Protocol.S2C_OPEN_GUI, beforeLogout).isEmpty(), 5000);
        Messages.ModeState msRelock = ProtocolCodec.parseModeState(frames(Protocol.S2C_MODE_STATE, beforeLogout).get(0).frame);
        Messages.OpenGui ogRelock = ProtocolCodec.parseOpenGui(frames(Protocol.S2C_OPEN_GUI, beforeLogout).get(0).frame);
        assertEquals(Protocol.UI_MODE_GUI, msRelock.mode);
        assertEquals(1, msRelock.guiOpen);
        assertEquals(Protocol.REASON_REAUTH, msRelock.reason, "/logout relock ModeState reason = REAUTH");
        assertEquals(Protocol.FORM_LOGIN, ogRelock.form, "/logout of a registered account re-opens the LOGIN form");
        assertEquals(Protocol.GUI_REASON_REAUTH, ogRelock.reason, "/logout relock OpenGui reason = REAUTH");
        Account loggedOut = Storage.now(storage.findByName("cmduser")).orElseThrow();
        assertEquals(3, loggedOut.sessionEpoch, "register auto-login(1) + password change(2) + logout(3)");
        assertNull(loggedOut.sessionIp);

        // /login <new password> works with the password set before logout.
        Thread.sleep(820);
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "login", newPassword);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertPrefixed("Login successful");

        // /unregister <password>: account is hard-deleted, player relocked as unregistered.
        int beforeUnreg = bridge.sent.size();
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "unregister", newPassword);
        pumpUntil(() -> chatContains("account has been deleted"), 15000);
        assertPrefixed("account has been deleted");
        assertTrue(Storage.now(storage.findByName("cmduser")).isEmpty(), "unregister hard-deletes the account row");
        // RSA generation for the new episode is async: wait for the fresh Challenge, then the state.
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, beforeUnreg).isEmpty(), 8000);
        assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));

        // Audit: all key events recorded; no password or hash ever appears.
        String audit = auditText();
        assertTrue(audit.contains("\"event\":\"REGISTER\""), "REGISTER audit present");
        assertTrue(audit.contains("\"event\":\"PASSWORD_CHANGE\""), "PASSWORD_CHANGE audit present");
        assertTrue(audit.contains("\"event\":\"LOGOUT\""), "LOGOUT audit present");
        for (String secret : new String[]{password, newPassword, changed.passwordHash, loggedOut.passwordHash}) {
            assertFalse(audit.contains(secret), "audit must never contain a password or hash");
        }
        for (String c : bridge.chats) {
            assertFalse(c.contains(password) || c.contains(newPassword), "chat feedback never echoes passwords");
        }
    }

    /**
     * task-64 regression: the third wrong password on the vanilla chat-command path must end the
     * connection with KICK(25 ERR_TOO_MANY_ATTEMPTS) + one localized disconnect. Before the fix
     * handleLoginFailure marked the outcome terminal while remainingAttempts hit zero, so the
     * generic terminal branch closed the session before the ERR_INVALID_PASSWORD branch and the
     * client stayed connected with no KICK frame. The first two failures still only send the
     * localized error and rotate the Challenge (remaining 3→2→1); no ban KICK 23/24 is emitted
     * because the default account-ban threshold (5) is above maxFailuresPerConnection (3).
     */
    @Test
    void thirdWrongChatLoginKicksWithTooManyAttemptsAndDisconnects() throws Exception {
        start(build("", true, false), name);
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty(), 8000);
        sayHelloChat();
        Thread.sleep(820);
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertPrefixed("Registration successful");

        int postReg = bridge.sent.size();
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && !frames(Protocol.S2C_AUTH_CHALLENGE, postReg).isEmpty(), 10000);

        // Wrong #1 and #2: localized failure only; still connected, no KICK frame, attempts decrement.
        for (int i = 1; i <= 2; i++) {
            Thread.sleep(820);
            bridge.chats.clear();
            manager.handleSelfCommand(uuid, "login", "WrongPass!2345");
            pumpUntil(() -> chatContains("Incorrect password"), 15000);
            assertTrue(frames(Protocol.S2C_KICK, 0).isEmpty(), "no KICK before the third failure");
            assertTrue(bridge.disconnects.isEmpty(), "no disconnect before the third failure");
            assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
            Thread.sleep(60);
            pumpFor(120);
        }

        // Wrong #3: KICK(25 ERR_TOO_MANY_ATTEMPTS) frame + exactly one disconnect, session closed.
        Thread.sleep(820);
        bridge.chats.clear();
        int kickBefore = frames(Protocol.S2C_KICK, 0).size();
        manager.handleSelfCommand(uuid, "login", "WrongPass!2345");
        pumpUntil(() -> frames(Protocol.S2C_KICK, 0).size() > kickBefore && !bridge.disconnects.isEmpty(), 15000);
        assertTrue(chatContains("Incorrect password"), "third wrong /login still reports the localized failure");
        List<AuthFlowTest.Sent> kicks = frames(Protocol.S2C_KICK, 0);
        Messages.Kick kick = ProtocolCodec.parseKick(kicks.get(kicks.size() - 1).frame);
        assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS, kick.reason, "third wrong /login must emit KICK reason 25");
        assertEquals(1, bridge.disconnects.size(), "third wrong /login must disconnect the player exactly once");
        assertTrue(I18n.stripFormatting(bridge.disconnects.get(0)).contains("Too many"),
                "disconnect reason must be the localized too-many-attempts message: " + bridge.disconnects.get(0));
        assertFalse(manager.isAuthenticated(uuid), "locked player stays unauthenticated");
        assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
        for (String c : bridge.chats) {
            assertFalse(c.contains("WrongPass!2345"), "chat feedback must never echo the attempted password");
        }
    }

    @Test
    void noHelloLogoutLateLocaleRefreshesWholeReminderGroup() throws Exception {
        start(build("", true, false), name);
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty(), 8000);
        // no ClientHello at all: drive the grace timer until the vanilla guide + persistent title start.
        pumpUntil(() -> {
            manager.tick();
            return bridge.chats.stream().anyMatch(c -> c.contains("Not registered"));
        }, 8000);
        pumpUntil(() -> !bridge.actionbars.isEmpty(), 4000);
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        int postReg = bridge.sent.size();
        bridge.actionbars.clear();
        bridge.reminderTitles.clear();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && !frames(Protocol.S2C_AUTH_CHALLENGE, postReg).isEmpty()
                && !bridge.actionbars.isEmpty(), 10000);
        // For no-hello/vanilla clients relockAfterLogout resets mode to 0 (unknown) rather than
        // UI_MODE_CHAT(2); a late locale change must still refresh title+subtitle+actionbar.
        int titlesBefore = bridge.reminderTitles.size();
        int barsBefore = bridge.actionbars.size();
        manager.onLocaleUpdate(uuid, "zh_cn");
        assertTrue(bridge.reminderTitles.size() > titlesBefore, "no-hello login title refreshed on late locale");
        String zhTitle = bridge.reminderTitles.get(bridge.reminderTitles.size() - 1);
        assertTrue(zhTitle.startsWith("登录|") && zhTitle.contains("/login"), "zh login title+command subtitle: " + zhTitle);
        String zhBar = I18n.stripFormatting(bridge.actionbars.get(bridge.actionbars.size() - 1));
        assertTrue(zhBar.contains("剩余时间") && zhBar.contains("剩余次数：3"), "zh actionbar: " + zhBar);
        assertTrue(bridge.actionbars.size() > barsBefore);
    }

    @Test
    void actionbarShowsCountdownRealAttemptsAndRefreshesOnLateLocale() throws Exception {
        start(build("", true, false), name);
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty(), 8000);
        sayHelloChat();
        pumpUntil(() -> !bridge.actionbars.isEmpty(), 8000);
        String first = I18n.stripFormatting(bridge.actionbars.get(bridge.actionbars.size() - 1));
        assertTrue(first.contains("Time left:") && first.contains("Attempts left: 3"),
                "actionbar shows countdown + real initial attempts: " + first);
        String titleGroup = bridge.reminderTitles.get(bridge.reminderTitles.size() - 1);
        assertTrue(titleGroup.startsWith("Register|"), "title shows Register: " + titleGroup);
        String subtitle = titleGroup.substring(titleGroup.indexOf('|') + 1);
        assertTrue(subtitle.contains("/register"), "subtitle is the command hint: " + subtitle);
        assertFalse(subtitle.matches("(?s).*\\d+s.*"), "subtitle no longer carries the countdown: " + subtitle);

        // Register, logout and verify the new Login episode restarts the actionbar at 3 attempts.
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertPrefixed("Registration successful");
        int afterReg = bridge.sent.size();
        bridge.actionbars.clear();
        bridge.reminderTitles.clear();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && !frames(Protocol.S2C_AUTH_CHALLENGE, afterReg).isEmpty()
                && !bridge.actionbars.isEmpty(), 10000);
        String loginStart = bridge.actionbars.get(bridge.actionbars.size() - 1);
        assertTrue(I18n.stripFormatting(loginStart).contains("Attempts left: 3"),
                "logout starts a fresh 3-attempt episode: " + loginStart);
        assertTrue(bridge.reminderTitles.get(bridge.reminderTitles.size() - 1).startsWith("Login|"),
                "logout re-shows the Login title: " + bridge.reminderTitles);
        int secBefore = actionbarSeconds(loginStart);

        // The actionbar refreshes every second without re-sending title/fade: only the overlay ticks down.
        Thread.sleep(1100);
        manager.tick();
        pumpUntil(() -> bridge.actionbars.size() >= 2, 5000);
        int secAfter = actionbarSeconds(bridge.actionbars.get(bridge.actionbars.size() - 1));
        assertTrue(secAfter < secBefore, "countdown ticks down every second: " + secBefore + " -> " + secAfter);
        int titlesAtTick = bridge.reminderTitles.size();
        Thread.sleep(1100);
        manager.tick();
        pumpUntil(() -> bridge.actionbars.size() >= 3, 5000);
        assertEquals(titlesAtTick, bridge.reminderTitles.size(), "per-second refresh must not reset the title fade");

        // Wrong #1 and #2: real remainingAttempts 3 -> 2 -> 1, refreshed immediately on the actionbar.
        for (int i = 1; i <= 2; i++) {
            Thread.sleep(820);
            int before = bridge.actionbars.size();
            String expected = "Attempts left: " + (3 - i);
            manager.handleSelfCommand(uuid, "login", "WrongPass!2345");
            pumpUntil(() -> {
                manager.tick();
                return bridge.actionbars.subList(Math.min(before, bridge.actionbars.size()), bridge.actionbars.size())
                        .stream().anyMatch(a -> I18n.stripFormatting(a).contains(expected));
            }, 8000);
            assertTrue(I18n.stripFormatting(bridge.actionbars.get(bridge.actionbars.size() - 1)).contains(expected),
                    "actionbar shows real remaining attempts: " + expected);
        }

        // Late ClientSettings locale change: resend title+subtitle+actionbar in zh_cn, same attempts (1).
        int titlesBeforeLocale = bridge.reminderTitles.size();
        manager.onLocaleUpdate(uuid, "zh_cn");
        assertTrue(bridge.reminderTitles.size() > titlesBeforeLocale, "late locale change refreshes the title group");
        String zhTitle = bridge.reminderTitles.get(bridge.reminderTitles.size() - 1);
        assertTrue(zhTitle.startsWith("登录|") && zhTitle.contains("/login"), "zh title+command subtitle: " + zhTitle);
        String zhBar = I18n.stripFormatting(bridge.actionbars.get(bridge.actionbars.size() - 1));
        assertTrue(zhBar.contains("剩余时间") && zhBar.contains("剩余次数：1"),
                "zh actionbar keeps the real attempts: " + zhBar);

        // Third wrong /login: KICK(25) + disconnect and the actionbar is cleared.
        Thread.sleep(820);
        bridge.actionbars.clear();
        bridge.clearedReminders.clear();
        manager.handleSelfCommand(uuid, "login", "WrongPass!2345");
        pumpUntil(() -> !bridge.disconnects.isEmpty() && !bridge.clearedReminders.isEmpty(), 8000);
        assertTrue(frames(Protocol.S2C_KICK, 0).stream().anyMatch(f -> {
            try {
                return ProtocolCodec.parseKick(f.frame).reason == ResultCode.ERR_TOO_MANY_ATTEMPTS;
            } catch (Exception e) {
                return false;
            }
        }), "third wrong login still emits KICK 25");
        assertTrue(bridge.actionbars.contains("<clear>"), "the actionbar is cleared on kick/logout");
    }

    private static int actionbarSeconds(String actionbar) {
        String plain = I18n.stripFormatting(actionbar);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:Time left:|剩余时间：)\\s*(\\d+)")
                .matcher(plain);
        assertTrue(m.find(), "actionbar has a seconds value: " + actionbar);
        return Integer.parseInt(m.group(1));
    }

    @Test
    void loginGuiReopensGuiAndAdminCommandsWorkWithAudit() throws Exception {
        start(build("", false, false), "GuiUser");
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty(), 8000);
        Messages.Challenge ch = lastChallenge(from);
        assertEquals("UniLogin", ch.title);
        assertEquals("", ch.welcome, "default serverAnnouncement='' => zero-length welcome");
        assertEquals(369, frames(Protocol.S2C_AUTH_CHALLENGE, from).get(0).frame.length,
                "default challenge appFrameLen = 39 + L_pub(294) + L_regex(28) + L_title(8) + 0 = 369 (same as Fabric/NeoForge)");
        sayHelloChat();

        // /login gui from chat mode: ModeState(GUI, guiOpen=1, reason=COMMAND) + OpenGui(form, reason=COMMAND)
        int guiFrom = bridge.sent.size();
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "login", "gui");
        pumpUntil(() -> !frames(Protocol.S2C_OPEN_GUI, guiFrom).isEmpty(), 5000);
        Messages.ModeState ms = ProtocolCodec.parseModeState(frames(Protocol.S2C_MODE_STATE, guiFrom).get(0).frame);
        Messages.OpenGui og = ProtocolCodec.parseOpenGui(frames(Protocol.S2C_OPEN_GUI, guiFrom).get(0).frame);
        assertEquals(Protocol.UI_MODE_GUI, ms.mode);
        assertEquals(1, ms.guiOpen);
        assertEquals(Protocol.REASON_COMMAND, ms.reason);
        assertEquals(Protocol.FORM_REGISTER, og.form, "unregistered player gets the REGISTER form");
        assertEquals(Protocol.GUI_REASON_COMMAND, og.reason);
        assertTrue(ms.remainingAuthTimeoutSeconds >= 1);

        // Cooldown: an immediate second /login gui must not emit another OPEN_GUI, only a wait hint.
        int cooldownFrom = bridge.sent.size();
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "login", "gui");
        pumpFor(250);
        assertTrue(frames(Protocol.S2C_OPEN_GUI, cooldownFrom).isEmpty(), "re-open within guiReopenCooldownMs is suppressed");
        assertTrue(chatContains("Verifying, please wait") || chatContains("wait"), "cooldown feedback is localized");

        // Non-admin player (unauthenticated, op 0) is denied without learning account data.
        bridge.chats.clear();
        AuthManager.Actor player = new AuthManager.Actor(uuid, "GuiUser", "203.0.113.50", false, 0);
        manager.handleAdminCommand(player, "info AdmUser");
        pumpUntil(() -> chatContains("permission"), 3000);
        assertFalse(chatContains("Auth source"), "denied user must not see account info");

        // Console admin: register / info / changepassword / unban / binduuid / migrate / purge / reload.
        AuthManager.Actor console = new AuthManager.Actor(null, "CONSOLE", null, true, 4);
        bridge.chats.clear();
        manager.handleAdminCommand(console, "register AdmUser Passw0rd!");
        pumpUntil(() -> chatContains("Account created for AdmUser"), 8000);
        Account adm = Storage.now(storage.findByName("admuser")).orElseThrow();
        assertEquals("OFFLINE", adm.authSource);
        assertEquals("ADMIN", adm.registerIp);
        assertEquals("ADMIN", adm.registerIp);
        assertTrue(PasswordHasher.verify("Passw0rd!".getBytes(java.nio.charset.StandardCharsets.UTF_8), adm.passwordHash));

        bridge.chats.clear();
        manager.handleAdminCommand(console, "info AdmUser");
        pumpUntil(() -> chatContains("UniLogin account info: AdmUser"), 5000);
        assertTrue(chatContains("Auth source: OFFLINE"));
        assertFalse(bridge.chats.stream().anyMatch(c -> c.contains("$unilogin$")), "info never prints the hash");
        assertFalse(chatContains("Passw0rd!"), "info never prints the password");

        bridge.chats.clear();
        manager.handleAdminCommand(console, "changepassword AdmUser NewAdmPass1!");
        pumpUntil(() -> chatContains("Password of AdmUser changed"), 8000);
        Account adm2 = Storage.now(storage.findByName("admuser")).orElseThrow();
        assertTrue(PasswordHasher.verify("NewAdmPass1!".getBytes(java.nio.charset.StandardCharsets.UTF_8), adm2.passwordHash));

        bridge.chats.clear();
        manager.handleAdminCommand(console, "unban AdmUser");
        pumpUntil(() -> chatContains("cleared for AdmUser"), 5000);

        bridge.chats.clear();
        manager.handleAdminCommand(console, "binduuid AdmUser 12345678-1234-4123-8123-123456789abc");
        pumpUntil(() -> chatContains("is now bound to UUID"), 5000);
        Account bound = Storage.now(storage.findByName("admuser")).orElseThrow();
        assertEquals("12345678-1234-4123-8123-123456789abc", bound.uuid);
        assertEquals("PREMIUM_VERIFIED", bound.authSource);

        bridge.chats.clear();
        manager.handleAdminCommand(console, "migrate AdmUser");
        pumpUntil(() -> chatContains("No pending migration"), 5000);

        bridge.chats.clear();
        manager.handleAdminCommand(console, "purge 1");
        pumpUntil(() -> chatContains("To confirm, enter"), 5000);
        bridge.chats.clear();
        manager.handleAdminCommand(console, "purge 1 confirm");
        pumpUntil(() -> chatContains("Purge complete") || chatContains("No accounts matched"), 5000);

        // reload: write the current config to disk, then reload applies it and reports key names.
        Files.writeString(tmp.resolve("config.json"), ConfigLoader.toPrettyJson(cfg));
        bridge.chats.clear();
        manager.handleAdminCommand(console, "reload");
        pumpUntil(() -> chatContains("Configuration and language files reloaded"), 5000);

        // A successful /login gui now opens the LOGIN form (account exists with a password) and allows chat.
        Thread.sleep(1100);
        bridge.chats.clear();
        int from2 = bridge.sent.size();
        manager.handleSelfCommand(uuid, "login", "gui");
        pumpUntil(() -> !frames(Protocol.S2C_OPEN_GUI, from2).isEmpty(), 5000);
        Messages.OpenGui og2 = ProtocolCodec.parseOpenGui(frames(Protocol.S2C_OPEN_GUI, from2).get(0).frame);
        assertNotNull(og2);

        String audit = auditText();
        assertTrue(audit.contains("\"event\":\"ADMIN_CMD\""), "ADMIN_CMD audit records present");
        assertTrue(audit.contains("\"result\":\"DENIED\""), "permission denial is audited as DENIED");
        assertTrue(audit.contains("\"action\":\"register\"") && audit.contains("\"action\":\"binduuid\"")
                && audit.contains("\"action\":\"reload\"") && audit.contains("\"action\":\"purge\""),
                "admin actions are individually audited");
        assertFalse(audit.contains("Passw0rd!") || audit.contains("NewAdmPass1!"), "audit never contains admin-chosen passwords");
        assertFalse(audit.contains("$unilogin$"), "audit never contains hashes");
    }

    @Test
    void unconfirmedIpSkipsRegistrationLimitAndIpRiskControls() throws Exception {
        start(build("", false, false), "LoopUser");
        // Unconfirmed effective IP (loopback direct or an unimplemented proxy mode): IP features are
        // disabled entirely, so the per-IP registration limit (default 3) is not applied.
        bridge.ipConfirmed = false;
        for (int i = 0; i < 4; i++) {
            String n = "LoopUser" + i;
            UUID u = UUID.fromString(AuthManager.offlineUuid(n));
            int from = bridge.sent.size();
            bridge.additionalOnline.add(u);
            manager.onPlayerJoin(u, n, u, false, false);
            pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty(), 8000);
            manager.handleSelfCommand(u, "register", password + " " + password);
            pumpUntil(() -> manager.getAuthState(u) == AuthState.AUTHENTICATED, 15000);
        }
        assertEquals(4, Storage.now(storage.countAccountsByIp("203.0.113.50")),
                "4 accounts on the same unconfirmed IP: limit (3) skipped");
        // With a confirmed real IP the limit applies again: the 5th registration is rejected with 22.
        bridge.ipConfirmed = true;
        String n5 = "LoopUser4";
        UUID u5 = UUID.fromString(AuthManager.offlineUuid(n5));
        int from = bridge.sent.size();
        bridge.chats.clear();
        bridge.additionalOnline.add(u5);
        manager.onPlayerJoin(u5, n5, u5, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty(), 8000);
        manager.handleSelfCommand(u5, "register", password + " " + password);
        pumpUntil(() -> chatContains("too many") || chatContains("maximum") || chatContains("limit"), 15000);
        assertFalse(manager.isAuthenticated(u5));
        assertTrue(Storage.now(storage.findByName("loopuser4")).isEmpty());
    }

    /**
     * 1.19.4 Forge: PlayerList.placeNewPlayer runs the playerdata load before the connection
     * exists and before players.add, so the full join cannot teleport to void there. The early
     * hook creates only a filter-only placeholder (pre-void + locked-info filters active); the
     * PlayerLoggedInEvent path promotes it via onPlayerJoin once the player is really online.
     */
    @Test
    void earlyPlaceholderFiltersJoinWindowThenPromotesOnPlayerJoin() throws Exception {
        start(build("", true, false), name);
        manager.onPlayerEarlyJoin(uuid, name);
        assertTrue(manager.hasSession(uuid), "placeholder session exists");
        assertTrue(manager.hasPendingEarlyJoin(uuid), "placeholder flagged as pending early join");
        assertTrue(manager.isLocked(uuid), "placeholder counts as locked for outbound filters");
        assertTrue(manager.shouldFilterPreVoidOutbound(uuid, "minecraft:overworld"),
                "pre-void filter active during the join window");
        assertTrue(manager.shouldFilterLockedInfo(uuid), "locked-info filter active during the join window");
        // The placeholder is not a usable auth session: ClientHello must not produce ModeState.
        int before = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpFor(80);
        assertTrue(frames(Protocol.S2C_MODE_STATE, before).isEmpty(), "placeholder must ignore auth frames");
        // PlayerLoggedInEvent promotes the placeholder: no alreadyOnline kick, real session + void.
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !manager.hasPendingEarlyJoin(uuid) && manager.isVoidLocked(uuid), 15000);
        assertTrue(bridge.disconnects.isEmpty(), "promotion must not disconnect the joining player");
        assertTrue(manager.hasSession(uuid));
        assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
        assertFalse(manager.shouldFilterPreVoidOutbound(uuid, "unilogin:void"),
                "once inside void the pre-void filter is off (void chunks/position flow normally)");
        assertTrue(manager.shouldFilterLockedInfo(uuid), "locked-info filter stays active inside void");
        assertFalse(manager.hasPendingEarlyJoin(uuid), "placeholder flag cleared after promotion");
    }

    /**
     * 1.19.4 Forge raw69-zh: a hello client's ClientHello locale is authoritative; the per-tick
     * vanilla settings poll (player.getLanguage(), default en_US) must not override it and flash
     * the reminders into English. No-hello sessions keep following vanilla ClientSettings.
     */
    @Test
    void clientHelloLocaleIsAuthoritativeForTheServerTickPoll() throws Exception {
        start(build("", true, false), name);
        assertFalse(manager.usesClientHelloLocale(uuid), "no session yet");
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty(), 8000);
        assertFalse(manager.usesClientHelloLocale(uuid), "no-hello session follows vanilla ClientSettings");
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("zh_cn", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> manager.usesClientHelloLocale(uuid), 5000);
        assertTrue(manager.usesClientHelloLocale(uuid), "compatible hello client uses its ClientHello locale");
        // A late explicit ClientSettings change still refreshes (supported by the mixin hook), the
        // flag only tells the tick poll not to feed the stale vanilla default every tick.
        manager.onLocaleUpdate(uuid, "en_us");
        assertTrue(manager.usesClientHelloLocale(uuid), "hello session stays hello-authoritative");
    }
    @Test
    void thirdFailedChatRegisterKicksWithTooManyAttempts() throws Exception {
        start(build("", true, false), name);
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty(), 8000);
        sayHelloChat();
        Thread.sleep(820);
        for (int i = 1; i <= 3; i++) {
            int kicksBefore = frames(Protocol.S2C_KICK, 0).size();
            bridge.chats.clear();
            manager.handleSelfCommand(uuid, "register", "123 123");
            pumpUntil(() -> chatContains("too short"), 15000);
            if (i < 3) {
                assertEquals(kicksBefore, frames(Protocol.S2C_KICK, 0).size(),
                        "no KICK before the third failed /register");
                assertTrue(bridge.disconnects.isEmpty(), "no disconnect before the third failed /register");
                assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
                Thread.sleep(820);
            } else {
                pumpUntil(() -> frames(Protocol.S2C_KICK, 0).size() > kicksBefore && !bridge.disconnects.isEmpty(),
                        5000);
                List<AuthFlowTest.Sent> kicks = frames(Protocol.S2C_KICK, 0);
                Messages.Kick kick = ProtocolCodec.parseKick(kicks.get(kicks.size() - 1).frame);
                assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS, kick.reason,
                        "third failed /register must emit KICK reason 25");
                assertEquals(1, bridge.disconnects.size(), "third failed /register disconnects exactly once");
                assertTrue(I18n.stripFormatting(bridge.disconnects.get(0)).contains("Too many"));
                assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
                for (String c : bridge.chats) {
                    assertFalse(c.contains("123 123"), "chat feedback must never echo the attempted password");
                }
            }
        }
    }

    @Test
    void twoFailedChatRegistersThenValidRegisterSucceeds() throws Exception {
        start(build("", true, false), name);
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty(), 8000);
        sayHelloChat();
        Thread.sleep(820);
        for (int i = 1; i <= 2; i++) {
            bridge.chats.clear();
            manager.handleSelfCommand(uuid, "register", "123 123");
            pumpUntil(() -> chatContains("too short"), 15000);
            assertTrue(frames(Protocol.S2C_KICK, 0).isEmpty() && bridge.disconnects.isEmpty(),
                    "no kick after " + i + " failed /register");
            Thread.sleep(820);
        }
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertTrue(chatContains("Registration successful"), "valid /register after 2 failures succeeds");
        assertTrue(bridge.disconnects.isEmpty());
    }

}
