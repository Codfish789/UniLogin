package io.github.codfish789.unilogin.core.runtime;


import io.github.codfish789.unilogin.testutil.J8;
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

    /** Drives the server tick (normally called by the Forge server tick event) while pumping. */
    private void tickFor(long ms) throws Exception {
        long until = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < until) {
            manager.tick();
            pumpFor(50);
        }
    }

    private static int actionbarSeconds(String legacy) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)")
                .matcher(I18n.stripFormatting(legacy));
        assertTrue(m.find(), "no number in actionbar: " + legacy);
        return Integer.parseInt(m.group(1));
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
                String t = J8.readString(tmp.resolve("logs/unilogin-audit.log"));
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
        String longAnn = J8.repeat("x", 600);
        String projected = AuthManager.plainAnnouncementProjection(longAnn, "P");
        assertEquals(512, projected.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, "welcome truncated to <=512 UTF-8 bytes");
        // multi-byte code points are never split
        String cjk = J8.repeat("欢", 300);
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
        assertTrue(J8.isEmpty(Storage.now(storage.findByName("cmduser"))));

        // /register <pw> <confirm> after the 750ms submit cooldown.
        Thread.sleep(820);
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertPrefixed("Registration successful");
        Account acc = Storage.now(storage.findByName("cmduser")).get();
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
        Account changed = Storage.now(storage.findByName("cmduser")).get();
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
        Account loggedOut = Storage.now(storage.findByName("cmduser")).get();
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
        assertTrue(J8.isEmpty(Storage.now(storage.findByName("cmduser"))), "unregister hard-deletes the account row");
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
     * Regression for the 1.16.5/1.20.1-family bug found on 1.19.4-Forge: a third wrong chat
     * {@code /login} only closed the session (generic terminal branch) and never sent
     * KICK(25 ERR_TOO_MANY_ATTEMPTS) + disconnect. The last allowed failure must be handled before
     * the generic terminal branch, while failures #1/#2 stay a localized error with 3->2->1.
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

    /**
     * 2026-12-25 UX clarification: title = colored gradient "[ Register ]"/"[ Login ]", subtitle =
     * static command hint ONLY (no countdown), actionbar/overlay = "Time left: Ns · Attempts
     * left: N" with the server's real remaining attempts. The vanilla/no-ClientHello path must
     * receive all three after grace; the actionbar refreshes every second with a decreasing
     * countdown; auth clears title + actionbar; /logout re-shows Login; wrong passwords update
     * the actionbar 3 -> 2 -> 1 and the third failure kicks 25 + disconnects + clears the
     * actionbar.
     */
    @Test
    void vanillaReminderUsesTitleStaticSubtitleAndActionbarWithRealAttempts() throws Exception {
        start(build("", true, false), name);
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> {
            manager.tick();
            return !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty();
        }, 10000);
        // No ClientHello/Mod at all: the vanilla path must still get title + subtitle + actionbar.
        pumpUntil(() -> {
            manager.tick();
            return !bridge.reminderActionbars.isEmpty();
        }, 12000);
        assertFalse(bridge.reminderTitles.isEmpty(), "vanilla path receives the persistent title");
        String firstTitle = bridge.reminderTitles.get(0);
        assertTrue(firstTitle.startsWith("Register|"), "register title: " + firstTitle);
        String sub = firstTitle.substring(firstTitle.indexOf('|') + 1);
        assertEquals("&b/register&r &7<password> <confirm>", sub,
                "subtitle carries ONLY the static command hint (no countdown)");
        assertFalse(I18n.stripFormatting(sub).contains("{seconds}"), "no unresolved placeholder");
        // Exactly one short initial guide on the vanilla path.
        long guides = bridge.chats.stream()
                .filter(c -> I18n.stripFormatting(c).contains("Not registered. Use /register")).count();
        assertEquals(1, guides, "vanilla path gets exactly one short initial guide: " + bridge.chats);

        // First actionbar: localized countdown + real attempts=3, numbers gold bold.
        String bar0 = bridge.reminderActionbars.get(0);
        String plain0 = I18n.stripFormatting(bar0);
        assertTrue(plain0.contains("Time left:") && plain0.contains("Attempts left: 3"),
                "actionbar carries countdown and attempts: " + plain0);
        assertTrue(bar0.contains("&6") && !bar0.contains("&l"), "numbers are gold, non-bold v2: " + bar0);
        int sec0 = actionbarSeconds(bar0);
        int barCount = bridge.reminderActionbars.size();
        pumpUntil(() -> {
            manager.tick();
            return bridge.reminderActionbars.size() > barCount;
        }, 5000);
        int sec1 = actionbarSeconds(bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1));
        assertTrue(sec1 < sec0, "actionbar countdown decreases every second: " + sec0 + " -> " + sec1);

        // Register via chat -> success clears title + actionbar (empty overlay) and stops refreshes.
        Thread.sleep(820);
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        tickFor(1300);
        assertTrue(bridge.titleClears.get() >= 1, "auth success clears the title");
        assertTrue(bridge.actionbarClears.get() >= 1, "auth success clears the actionbar");
        assertEquals(bridge.titleClears.get(), bridge.actionbarClears.get(),
                "title and actionbar are always cleared together");
        int barsAfterAuth = bridge.reminderActionbars.size();
        tickFor(1200);
        assertEquals(barsAfterAuth, bridge.reminderActionbars.size(), "no actionbar refreshes after auth");

        // /logout relocks: Login title/subtitle + actionbar return with a fresh attempt budget.
        // (/logout itself restarts the persistent reminder immediately for the non-GUI path.)
        int postReg = bridge.sent.size();
        int titlesBefore = bridge.reminderTitles.size();
        int barsBefore = bridge.reminderActionbars.size();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && !frames(Protocol.S2C_AUTH_CHALLENGE, postReg).isEmpty(), 10000);
        tickFor(400);
        assertTrue(bridge.reminderTitles.size() > titlesBefore, "/logout re-shows the persistent title");
        assertTrue(bridge.reminderActionbars.size() > barsBefore, "/logout re-shows the actionbar");
        String loginTitle = bridge.reminderTitles.get(bridge.reminderTitles.size() - 1);
        assertTrue(loginTitle.startsWith("Login|"), "relocked title is Login: " + loginTitle);
        assertTrue(loginTitle.endsWith("&b/login&r &7<password>"),
                "login subtitle is the static /login hint: " + loginTitle);
        assertTrue(I18n.stripFormatting(bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1))
                .contains("Attempts left: 3"), "fresh episode actionbar shows attempts 3");

        // Wrong password #1 and #2: localized error, actionbar updates 3 -> 2 -> 1, no kick yet.
        for (int i = 1; i <= 2; i++) {
            Thread.sleep(820);
            bridge.chats.clear();
            manager.handleSelfCommand(uuid, "login", "WrongPass!2345");
            pumpUntil(() -> chatContains("Incorrect password"), 15000);
            final int expected = 3 - i;
            long until = System.currentTimeMillis() + 3500;
            while (System.currentTimeMillis() < until) {
                manager.tick();
                pumpFor(50);
                String last = bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1);
                if (I18n.stripFormatting(last).contains("Attempts left: " + expected)) {
                    break;
                }
            }
            String lastBar = bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1);
            assertTrue(I18n.stripFormatting(lastBar).contains("Attempts left: " + expected),
                    "after wrong #" + i + " actionbar shows attempts " + expected + ": "
                            + I18n.stripFormatting(lastBar));
            assertTrue(frames(Protocol.S2C_KICK, 0).isEmpty(), "no KICK before the third failure");
        }

        // Wrong #3: KICK 25 + disconnect + title/actionbar cleared.
        Thread.sleep(820);
        bridge.chats.clear();
        int kickBefore = frames(Protocol.S2C_KICK, 0).size();
        manager.handleSelfCommand(uuid, "login", "WrongPass!2345");
        pumpUntil(() -> frames(Protocol.S2C_KICK, 0).size() > kickBefore && !bridge.disconnects.isEmpty(), 15000);
        List<AuthFlowTest.Sent> kicks = frames(Protocol.S2C_KICK, 0);
        assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS,
                ProtocolCodec.parseKick(kicks.get(kicks.size() - 1).frame).reason,
                "third wrong /login emits KICK reason 25");
        assertEquals(1, bridge.disconnects.size(), "third wrong /login disconnects exactly once");
        tickFor(200);
        assertTrue(bridge.actionbarClears.get() >= 1, "third failure clears the actionbar");
        int barsAfterKick = bridge.reminderActionbars.size();
        tickFor(1200);
        assertEquals(barsAfterKick, bridge.reminderActionbars.size(), "no actionbar after the kick clears it");
    }

    /**
     * 2026-12-25 i18n requirement: a late ClientSettings/language change (server observes the
     * player's locale after join) must re-send the WHOLE persistent reminder group in the new
     * locale: gradient title, static command subtitle AND the actionbar — not only the actionbar.
     * Also verifies subsequent per-second refreshes use the new locale and that switching back
     * refreshes all three again.
     */
    @Test
    void lateClientSettingsLanguageChangeRefreshesTitleSubtitleAndActionbar() throws Exception {
        start(build("", true, false), name);
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> {
            manager.tick();
            return !bridge.reminderActionbars.isEmpty();
        }, 12000);
        String enTitle = bridge.reminderTitles.get(bridge.reminderTitles.size() - 1);
        assertTrue(enTitle.startsWith("Register|"), "en_us title first: " + enTitle);
        assertTrue(enTitle.endsWith("&b/register&r &7<password> <confirm>"), "en_us static subtitle: " + enTitle);
        assertTrue(I18n.stripFormatting(bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1))
                .contains("Time left:"), "en_us actionbar first");

        // Late client locale change (vanilla CSettings): onLocaleUpdate is what ForgeEvents calls
        // each server tick with the player's negotiated language.
        int titlesBefore = bridge.reminderTitles.size();
        manager.onLocaleUpdate(uuid, "zh_CN");
        pumpUntil(() -> {
            manager.tick();
            return bridge.reminderTitles.size() > titlesBefore;
        }, 4000);
        String zhTitle = bridge.reminderTitles.get(bridge.reminderTitles.size() - 1);
        assertTrue(zhTitle.startsWith("注册|"), "title refreshed in zh_cn: " + zhTitle);
        assertTrue(zhTitle.endsWith(i18n.text("zh_cn", "unilogin.reminder.subtitle.register")),
                "subtitle refreshed in zh_cn: " + zhTitle);
        String zhBar = bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1);
        String zhPlain = I18n.stripFormatting(zhBar);
        assertTrue(zhPlain.matches(".*剩余时间：\\d+ 秒  ·  剩余次数：3.*"),
                "actionbar refreshed in zh_cn with real attempts (UX_STANDARD wording/spacing): " + zhPlain);
        assertTrue(zhBar.contains("&6") && !zhBar.contains("&l"), "numbers stay gold, non-bold after locale change: " + zhBar);

        // Next per-second refresh continues in the new locale.
        int barsBefore = bridge.reminderActionbars.size();
        pumpUntil(() -> {
            manager.tick();
            return bridge.reminderActionbars.size() > barsBefore;
        }, 4000);
        String zhBar2 = I18n.stripFormatting(bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1));
        assertTrue(zhBar2.matches(".*剩余时间：\\d+ 秒  ·  剩余次数：3.*"),
                "subsequent refresh stays zh_cn (UX_STANDARD wording/spacing): " + zhBar2);

        // Switch back to en_us: all three are refreshed again, not only the actionbar.
        int titlesBefore2 = bridge.reminderTitles.size();
        manager.onLocaleUpdate(uuid, "en_US");
        pumpUntil(() -> {
            manager.tick();
            return bridge.reminderTitles.size() > titlesBefore2;
        }, 4000);
        String enAgain = bridge.reminderTitles.get(bridge.reminderTitles.size() - 1);
        assertTrue(enAgain.startsWith("Register|") && enAgain.endsWith("&b/register&r &7<password> <confirm>"),
                "title+subtitle refreshed back to en_us: " + enAgain);
        assertTrue(I18n.stripFormatting(bridge.reminderActionbars.get(bridge.reminderActionbars.size() - 1))
                .contains("Time left:"), "actionbar refreshed back to en_us");
    }

    /**
     * 1.15.2 timebox result for isolationMode=void: the platform cannot enter a data-driven
     * unilogin:void dimension (no ModDimension registration), and the bridge reports it. The
     * runtime must then stay in lockdown: no teleport attempt (and certainly no per-tick
     * teleport/gamemode retry loop), anchor in the overworld, reminders still active, and
     * normal registration/auth still work.
     */
    @Test
    void unsupportedVoidIsolationFallsBackToLockdownWithoutTeleport() throws Exception {
        Config d = Config.defaults();
        Config.ProtocolCfg pp = d.protocol;
        Config.ProtocolCfg vp = new Config.ProtocolCfg(pp.challengeTtlMs, pp.noClientGraceTicks, pp.authTimeoutSeconds,
                pp.minSubmitIntervalMs, pp.maxInFlightPerPlayer, pp.maxInboundMessageBytes, pp.maxUsernameBytes,
                pp.guiReopenCooldownMs, pp.chatReminderIntervalSeconds, pp.chatReminderDisplay, "void");
        Config cfg = new Config(d.language, vp, d.threads, d.logging, d.security, d.auth, d.lan, d.premium,
                d.registration, d.bans, d.session, d.proxy, d.protection, d.ui, d.commands, d.audit, d.storage);
        start(cfg, name);
        bridge.supportsVoid = false; // 1.15.2 Forge bridge: no unilogin:void DimensionType
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> {
            manager.tick();
            return !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty();
        }, 10000);
        pumpUntil(() -> {
            manager.tick();
            return !bridge.reminderActionbars.isEmpty();
        }, 12000);
        tickFor(2500); // many server ticks with isolationMode=void configured
        assertTrue(bridge.teleports.isEmpty(), "no void teleport attempted when unsupported: " + bridge.teleports);
        assertEquals("minecraft:overworld", manager.anchorDimension(uuid),
                "lockdown anchor remains the original overworld position");
        assertTrue(bridge.reminderActionbars.stream()
                        .anyMatch(b -> I18n.stripFormatting(b).contains("Time left:")),
                "lockdown reminders (title/actionbar) still active under the void fallback");
        Thread.sleep(820);
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertTrue(bridge.teleports.isEmpty(), "still no teleport after authentication");
    }

    /**
     * P1 task-138: an authenticated player knocked into the air (zombie knockback) who runs
     * /logout must get a GROUNDED lockdown anchor (groundY+1 from the bridge's safe scan), not
     * the mid-air posY. Two airborne relock rounds are covered; login still works afterwards
     * and lockdown anchor capture never teleports by itself.
     */
    @Test
    void airborneLogoutAnchorsAtSafeGroundYTwoRoundsAndLoginRestores() throws Exception {
        start(build("", true, false), name); // default lockdown
        bridge.safeAnchorY = 64.0;           // simulated safe ground top (block y=63)
        bridge.pos = new double[]{-97.5, 67.3, -181.5, 0f, 0f}; // airborne at join
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> {
            manager.tick();
            return !frames(Protocol.S2C_AUTH_CHALLENGE, from).isEmpty();
        }, 10000);
        assertEquals(64.0, manager.anchor(uuid)[1], 1e-9,
                "join anchor uses the ground-safe Y (groundY+1), not the airborne posY");
        assertEquals(-97.5, manager.anchor(uuid)[0], 1e-9);
        assertEquals(-181.5, manager.anchor(uuid)[2], 1e-9);

        // Register -> authenticated on the ground (standing Y == groundY+1 stays identical).
        Thread.sleep(820);
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertEquals(64.0, manager.anchor(uuid)[1], 1e-9, "standing anchor unchanged");

        // Round 1: zombie knockback launches the player to y=68.4; immediate /logout.
        bridge.pos = new double[]{-97.5, 68.4, -181.5, 15f, -10f};
        int beforeLogout1 = bridge.sent.size();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && !frames(Protocol.S2C_AUTH_CHALLENGE, beforeLogout1).isEmpty(), 10000);
        assertEquals(64.0, manager.anchor(uuid)[1], 1e-9,
                "airborne /logout anchors at groundY+1 (never the floating y=68.4)");
        assertEquals(-97.5, manager.anchor(uuid)[0], 1e-9);
        assertEquals(-181.5, manager.anchor(uuid)[2], 1e-9);
        assertTrue(bridge.teleports.isEmpty(), "lockdown anchor capture never teleports by itself");

        // Login again -> authenticated; round 2: airborne at y=70.2 then /logout.
        Thread.sleep(820);
        manager.handleSelfCommand(uuid, "login", password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertEquals(64.0, manager.anchor(uuid)[1], 1e-9, "anchor stays grounded after login");
        bridge.pos = new double[]{-97.5, 70.2, -181.5, 0f, 0f};
        int beforeLogout2 = bridge.sent.size();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && !frames(Protocol.S2C_AUTH_CHALLENGE, beforeLogout2).isEmpty(), 10000);
        assertEquals(64.0, manager.anchor(uuid)[1], 1e-9, "second airborne /logout grounded again");
        assertTrue(bridge.teleports.isEmpty(), "still no anchor-capture teleport");

        // Login after the second grounded relock still works normally.
        Thread.sleep(820);
        manager.handleSelfCommand(uuid, "login", password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertEquals(64.0, manager.anchor(uuid)[1], 1e-9);
        assertTrue(bridge.chats.stream().anyMatch(c -> I18n.stripFormatting(c).contains("Login successful")),
                "login succeeds after grounded relock");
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
        Account adm = Storage.now(storage.findByName("admuser")).get();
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
        Account adm2 = Storage.now(storage.findByName("admuser")).get();
        assertTrue(PasswordHasher.verify("NewAdmPass1!".getBytes(java.nio.charset.StandardCharsets.UTF_8), adm2.passwordHash));

        bridge.chats.clear();
        manager.handleAdminCommand(console, "unban AdmUser");
        pumpUntil(() -> chatContains("cleared for AdmUser"), 5000);

        bridge.chats.clear();
        manager.handleAdminCommand(console, "binduuid AdmUser 12345678-1234-4123-8123-123456789abc");
        pumpUntil(() -> chatContains("is now bound to UUID"), 5000);
        Account bound = Storage.now(storage.findByName("admuser")).get();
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
        J8.writeString(tmp.resolve("config.json"), ConfigLoader.toPrettyJson(cfg));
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
        assertTrue(J8.isEmpty(Storage.now(storage.findByName("loopuser4"))));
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
