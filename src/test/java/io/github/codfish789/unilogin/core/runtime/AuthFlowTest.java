package io.github.codfish789.unilogin.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.config.ConfigLoader;
import io.github.codfish789.unilogin.core.crypto.AuthSubmitCrypto;
import io.github.codfish789.unilogin.core.crypto.Crypto;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.storage.Account;
import io.github.codfish789.unilogin.core.storage.Storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end protocol state-machine test without a Minecraft server: real SQLite storage, real
 * RSA-2048/AES-128-GCM frames, a fake bridge pumping main-thread tasks. Covers
 * Challenge → ClientHello → REGISTER → LOGIN, wrong password + rotation + retry, and audit output.
 */
class AuthFlowTest {
    @TempDir
    Path tmp;

    static final class Sent {
        final int type;
        final byte[] frame;

        Sent(int type, byte[] frame) {
            this.type = type;
            this.frame = frame;
        }
    }

    static final class FakeBridge implements RuntimeBridge {
        final List<Sent> sent = new CopyOnWriteArrayList<>();
        final List<String> chats = new CopyOnWriteArrayList<>();
        final List<String> disconnects = new CopyOnWriteArrayList<>();
        final List<String> titleStarts = new CopyOnWriteArrayList<>();
        final List<String> titleSubs = new CopyOnWriteArrayList<>();
        final List<String> titleActionbars = new CopyOnWriteArrayList<>();
        final List<String> titleClears = new CopyOnWriteArrayList<>();
        final ConcurrentLinkedQueue<Runnable> main = new ConcurrentLinkedQueue<>();
        final UUID uuid;
        final String name;
        public volatile boolean ipConfirmed = true;

        FakeBridge(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }

        public long now() {
            return System.currentTimeMillis();
        }

        public void runOnMain(Runnable task) {
            main.add(task);
        }

        public void sendFrame(UUID playerId, int messageType, byte[] appFrame) {
            sent.add(new Sent(messageType, appFrame));
        }

        public void chat(UUID playerId, String legacyText) {
            chats.add(legacyText);
        }

        public void disconnect(UUID playerId, String legacyText) {
            disconnects.add(legacyText);
        }

        public boolean isOnline(UUID playerId) {
            return uuid.equals(playerId);
        }

        public UUID findOnlineUuid(String usernameLower) {
            return name.toLowerCase(java.util.Locale.ROOT).equals(usernameLower) ? uuid : null;
        }

        public int opLevel(UUID playerId) {
            return 0;
        }

        public String playerIp(UUID playerId) {
            return "203.0.113.50";
        }

        public boolean isIpConfirmed(UUID playerId) {
            return ipConfirmed;
        }

        public String dimension(UUID playerId) {
            return "minecraft:overworld";
        }

        public double[] position(UUID playerId) {
            return new double[]{0.5, 64.0, 0.5, 0, 0};
        }

        public byte[] captureInventoryGzip(UUID playerId) {
            return null;
        }

        public boolean restoreInventoryGzip(UUID playerId, byte[] gzip) {
            return false;
        }

        public boolean teleport(UUID playerId, String dim, double x, double y, double z, float yaw, float pitch) {
            return true;
        }

        @Override
        public void titleStart(UUID playerId, String titleWord, boolean register, String subtitleLegacy,
                               int fadeIn, int stay, int fadeOut) {
            titleStarts.add(String.valueOf(titleWord) + "|" + register + "|" + subtitleLegacy + "|" + stay);
        }

        @Override
        public void titleSubtitle(UUID playerId, String subtitleLegacy) {
            titleSubs.add(subtitleLegacy);
        }

        @Override
        public void titleActionbar(UUID playerId, String actionbarLegacy) {
            titleActionbars.add(actionbarLegacy);
        }

        @Override
        public void titleClear(UUID playerId) {
            titleClears.add("clear");
        }
    }

    private FakeBridge bridge;
    private AuthManager manager;
    private Storage storage;
    private AuditLog audit;
    private Path auditFile;
    private final String name = "FlowTester";
    private final UUID uuid = UUID.fromString(AuthManager.offlineUuid("FlowTester"));
    private final String password = "E2ePass!2345";

    @BeforeEach
    void setUp() throws Exception {
        Config base = Config.defaults();
        auditFile = tmp.resolve("logs/unilogin-audit.log");
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(tmp.resolve("flow.db").toString(), 5000, "NORMAL", 1000),
                base.storage.h2, base.storage.jdbc, base.storage.pool, base.storage.writeQueue, 10000, 24,
                base.storage.reconnect);
        Config cfg = base.withStorage(st);
        storage = new Storage(cfg, tmp);
        storage.open();
        audit = new AuditLog(tmp, true, "logs/unilogin-audit.log", "NONE", 20, 30);
        bridge = new FakeBridge(uuid, name);
        manager = new AuthManager(cfg, tmp.resolve("config.json"), tmp, new I18n("en_us", tmp, null), audit, storage,
                bridge);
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

    private Sent last(int type, int fromIndex) {
        for (int i = bridge.sent.size() - 1; i >= fromIndex; i--) {
            Sent s = bridge.sent.get(i);
            if (s.type == type) {
                return s;
            }
        }
        return null;
    }

    private Messages.Challenge joinAndGetChallenge() throws Exception {
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> last(Protocol.S2C_AUTH_CHALLENGE, from) != null, 8000);
        return ProtocolCodec.parseChallenge(last(Protocol.S2C_AUTH_CHALLENGE, from).frame);
    }

    private void sayHello() throws Exception {
        int from = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> last(Protocol.S2C_MODE_STATE, from) != null, 3000);
    }

    private Messages.AuthResult submit(int action, Messages.Challenge ch, String pw, long rid) throws Exception {
        int from = bridge.sent.size();
        AuthSubmitCrypto.BuiltSubmit built = AuthSubmitCrypto.buildSubmit(
                Crypto.parseRsaPublicKeySpki(ch.rsaPublicKeyDer), ch.nonce, rid, action, name,
                pw.getBytes(StandardCharsets.UTF_8));
        manager.handleClientFrame(uuid, Protocol.C2S_AUTH_SUBMIT, built.appFrame);
        pumpUntil(() -> last(Protocol.S2C_AUTH_RESULT, from) != null, 20000);
        Messages.AuthResult ar = ProtocolCodec.parseAuthResult(last(Protocol.S2C_AUTH_RESULT, from).frame);
        assertEquals(rid, ar.requestId);
        return ar;
    }

    private Messages.Challenge awaitRotated(int fromIndex) throws Exception {
        pumpUntil(() -> last(Protocol.S2C_AUTH_CHALLENGE, fromIndex) != null, 8000);
        return ProtocolCodec.parseChallenge(last(Protocol.S2C_AUTH_CHALLENGE, fromIndex).frame);
    }

    @Test
    void registerThenLoginWrongPasswordRotationAndRetry() throws Exception {
        SecureRandom rnd = new SecureRandom();

        // --- first connection: REGISTER (auto-login default true) ---
        Messages.Challenge ch = joinAndGetChallenge();
        sayHello();
        Messages.AuthResult reg = submit(Protocol.ACTION_REGISTER, ch, password, rnd.nextLong() & Long.MAX_VALUE | 1L);
        assertEquals(0, reg.code, "REGISTER must succeed");
        assertEquals(Protocol.ACTION_REGISTER, reg.action);
        assertEquals(Protocol.AUTH_METHOD_PASSWORD, reg.authMethod);
        assertEquals(0xFF, reg.remainingAttempts);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 3000);
        Account stored = Storage.now(storage.findByName(name.toLowerCase(java.util.Locale.ROOT))).orElseThrow();
        assertTrue(stored.passwordHash.startsWith("$unilogin$bcrypt-sha256$12$"));
        assertTrue(stored.passwordHash.length() == 80, "BCrypt-SHA256 storage format is 80 chars");
        assertEquals("OFFLINE", stored.authSource);
        assertEquals(uuid.toString(), stored.offlineUuid);

        // audit line written asynchronously and contains no password/hash
        long until = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < until && (!Files.exists(auditFile) || !Files.readString(auditFile).contains("\"event\":\"REGISTER\""))) {
            Thread.sleep(30);
        }
        String auditText = Files.readString(auditFile);
        assertTrue(auditText.contains("\"event\":\"REGISTER\""), "REGISTER audit record present");
        assertTrue(auditText.contains("\"actor\":\"FlowTester\""));
        assertTrue(!auditText.contains(password), "audit must never contain the password");
        assertTrue(!auditText.contains(stored.passwordHash), "audit must never contain the password hash");

        // --- reconnect: LOGIN wrong password -> code 1, remaining decremented, challenge rotated ---
        manager.onPlayerQuit(uuid);
        Messages.Challenge ch2 = joinAndGetChallenge();
        sayHello();
        int beforeWrong = bridge.sent.size();
        Messages.AuthResult wrong = submit(Protocol.ACTION_LOGIN, ch2, "WrongPass!2345", (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(1, wrong.code, "wrong password must yield ERR_INVALID_PASSWORD");
        assertEquals(2, wrong.remainingAttempts, "connection attempts decremented 3->2");
        Messages.Challenge rotated = awaitRotated(beforeWrong);
        assertTrue(!java.util.Arrays.equals(ch2.nonce, rotated.nonce), "challenge rotated after failed login");

        // --- retry with the rotated challenge and the correct password ---
        Thread.sleep(Math.max(0, 820 - 0)); // minSubmitIntervalMs default 750
        ManagerState stateBefore = new ManagerState(manager.getAuthState(uuid));
        assertEquals(AuthState.UNAUTHENTICATED, stateBefore.state);
        Messages.AuthResult ok = submit(Protocol.ACTION_LOGIN, rotated, password, (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(0, ok.code, "correct password after one failure must succeed");
        assertEquals(Protocol.ACTION_LOGIN, ok.action);
        assertEquals(Protocol.AUTH_METHOD_PASSWORD, ok.authMethod);
        assertEquals(0xFF, ok.remainingAttempts);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 3000);

        Account after = Storage.now(storage.findByName(name.toLowerCase(java.util.Locale.ROOT))).orElseThrow();
        assertEquals(0, after.failedAttempts, "successful login clears account failure counter");
        assertTrue(after.lastLoginTime > 0);
        assertEquals("203.0.113.50", after.lastLoginIp);
        assertEquals(2, after.sessionEpoch, "register auto-login epoch 1 + password login epoch 2");
    }

    /**
     * UX_STANDARD §2/§3: persistent coloured title + per-second subtitle refresh in CHAT mode,
     * one green confirmation after authentication, a single short logout line with the clickable
     * [Window login] button and immediate persistent Login title after /logout, title cleared on
     * GUI/auto/auth, and hot reload switching chatReminderDisplay to chat with a 1s periodic line.
     */
    @Test
    void uxTitlesLogoutConfirmationAndReload() throws Exception {
        final SecureRandom rnd = new SecureRandom();
        Messages.Challenge ch = joinAndGetChallenge();
        assertTrue(bridge.titleStarts.isEmpty(), "no title before any CHAT guide is sent");
        sayHello(); // preferred UI mode CHAT -> short guide + persistent Register title
        pumpUntil(() -> !bridge.titleStarts.isEmpty(), 3000);
        assertEquals(1, bridge.chats.size(), "exactly one short initial guide, no periodic chatter yet");
        String guide = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(bridge.chats.get(0));
        assertTrue(guide.startsWith("[UniLogin]") && guide.contains("Not registered") && guide.contains("/register"),
                "REGISTER form guide is short /register: " + guide);
        assertTrue(!guide.contains("chat-command login") && !guide.contains("UniLogin commands"), "no legacy wording");
        String firstTitle = bridge.titleStarts.get(0);
        assertTrue(firstTitle.startsWith("Register|true|"), "REGISTER persistent title: " + firstTitle);
        assertTrue(firstTitle.contains("/register") && !firstTitle.matches("(?s).*\\d+s.*"),
                "subtitle carries only the command hint (no countdown): " + firstTitle);
        assertTrue(firstTitle.endsWith("|1000000"), "title fade uses huge stay (persistent)");
        String firstBar = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(
                bridge.titleActionbars.get(bridge.titleActionbars.size() - 1));
        assertTrue(firstBar.contains("Time left:") && firstBar.contains("Attempts left: 3"),
                "actionbar (smallest title) carries countdown + real attempts: " + firstBar);

        // Per-second countdown refresh: after >1s ONLY the actionbar is re-sent; title/fade are NOT reset.
        Thread.sleep(1100);
        manager.tick();
        pumpUntil(() -> bridge.titleActionbars.size() >= 2, 2000);
        assertEquals(1, bridge.titleStarts.size(), "only the subtitle is refreshed; title/fade not re-sent");
        assertTrue(io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(
                bridge.titleActionbars.get(bridge.titleActionbars.size() - 1)).contains("Attempts left: 3"),
                "refreshed actionbar still shows real attempts");
        assertTrue(bridge.titleSubs.isEmpty(), "no legacy subtitle countdown updates");
        assertEquals(1, bridge.chats.size(), "title display mode sends no periodic chat reminders");

        // Auth success: green confirmation line + persistent title cleared; nothing re-arms after auth.
        Messages.AuthResult reg = submit(Protocol.ACTION_REGISTER, ch, password, (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(0, reg.code);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 3000);
        assertTrue(bridge.chats.stream().anyMatch(c -> io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(c)
                .contains("Registration successful")), "one green success confirmation after GUI/protocol auth");
        assertTrue(!bridge.titleClears.isEmpty(), "auth success clears the persistent title");
        int startsAfterAuth = bridge.titleStarts.size();
        int barsAfterAuth = bridge.titleActionbars.size();
        Thread.sleep(1100);
        manager.tick();
        assertEquals(startsAfterAuth, bridge.titleStarts.size(), "no persistent title after authentication");
        assertEquals(barsAfterAuth, bridge.titleActionbars.size(), "no actionbar refresh after authentication");

        // /logout in compatible CHAT mode: exactly one short line ("Logged out." + clickable
        // [Window login] button), no second /login guide, persistent Login title starts immediately.
        bridge.chats.clear();
        int from = bridge.sent.size();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && bridge.sent.subList(from, bridge.sent.size()).stream()
                .anyMatch(s -> s.type == Protocol.S2C_AUTH_CHALLENGE), 8000);
        pumpUntil(() -> bridge.titleStarts.size() > startsAfterAuth, 2000);
        assertEquals(1, bridge.chats.size(), "exactly one short logout line, no extra guide: " + bridge.chats);
        String logoutLine = bridge.chats.get(0);
        String logoutPlain = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(logoutLine);
        assertTrue(!logoutLine.contains("{prefix}") && !logoutLine.contains("{guiButton}"),
                "logout line resolves every placeholder: " + logoutLine);
        assertTrue(logoutPlain.startsWith("[UniLogin]"), "logout line carries the localized prefix: " + logoutPlain);
        assertTrue(logoutPlain.contains("Logged out.") && logoutPlain.contains("[Window login]"),
                "logout line carries the clickable Window login label: " + logoutPlain);
        assertTrue(logoutLine.contains("[[[Window login]|/login gui]]"), "button is a safe RUN_COMMAND for /login gui");
        assertTrue(!logoutPlain.contains("Please log in"), "no legacy second login guide after logout");
        String loginTitle = bridge.titleStarts.get(bridge.titleStarts.size() - 1);
        assertTrue(loginTitle.startsWith("Login|false|"), "relock opens persistent Login title: " + loginTitle);
        assertTrue(loginTitle.contains("/login") && !loginTitle.matches("(?s).*\\d+s.*"),
                "login subtitle is command-only: " + loginTitle);
        assertTrue(io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(
                bridge.titleActionbars.get(bridge.titleActionbars.size() - 1)).contains("Attempts left: 3"),
                "relock actionbar restarts at 3 attempts");
        int barsBeforeLoginTick = bridge.titleActionbars.size();
        Thread.sleep(1100);
        manager.tick();
        assertTrue(bridge.titleActionbars.size() > barsBeforeLoginTick, "Login actionbar countdown refreshes every second");

        // Hot reload → chatReminderDisplay=chat with interval=1: title cleared, single-line chat
        // reminder arrives after ~1s and contains the countdown; no new titles.
        Path cfgFile = tmp.resolve("config.json");
        Files.write(cfgFile, ConfigLoader.toPrettyJson(manager.config()).getBytes(StandardCharsets.UTF_8));
        com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(
                new String(Files.readAllBytes(cfgFile), StandardCharsets.UTF_8)).getAsJsonObject();
        root.getAsJsonObject("protocol").addProperty("chatReminderDisplay", "chat");
        root.getAsJsonObject("protocol").addProperty("chatReminderIntervalSeconds", 1);
        Files.write(cfgFile, root.toString().getBytes(StandardCharsets.UTF_8));
        int clearsBefore = bridge.titleClears.size();
        int startsBeforeReload = bridge.titleStarts.size();
        bridge.chats.clear();
        manager.handleAdminCommand(new AuthManager.Actor(null, "CONSOLE", null, true, 4), "reload");
        pumpUntil(() -> "chat".equals(manager.config().protocol.chatReminderDisplay), 3000);
        pumpUntil(() -> bridge.titleClears.size() > clearsBefore, 2000);
        bridge.chats.clear(); // drop the admin "reloaded" reply before waiting for the reminder
        manager.tick();
        TimeUnit.MILLISECONDS.sleep(1200);
        manager.tick();
        pumpUntil(() -> !bridge.chats.isEmpty(), 2000);
        String reminder = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(bridge.chats.get(0));
        assertTrue(reminder.startsWith("[UniLogin]") && reminder.contains("/login") && reminder.contains("s left"),
                "display=chat sends a single-line short reminder with countdown: " + reminder);
        assertEquals(startsBeforeReload, bridge.titleStarts.size(), "chat display never starts a title");
    }

    private static final class ManagerState {
        final AuthState state;

        ManagerState(AuthState state) {
            this.state = state;
        }
    }
    @Test
    void thirdFailedRegisterAttemptKicksWithTooManyAttempts() throws Exception {
        SecureRandom rnd = new SecureRandom();
        Messages.Challenge ch = joinAndGetChallenge();
        sayHello();
        int from = bridge.sent.size();
        int disconnectsBefore = bridge.disconnects.size();
        for (int attempt = 1; attempt <= 3; attempt++) {
            int beforeSubmit = bridge.sent.size();
            Thread.sleep(820);
            Messages.AuthResult ar = submit(Protocol.ACTION_REGISTER, ch, "abc", (rnd.nextLong() & Long.MAX_VALUE) | 1L);
            assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, ar.code, "policy failure " + attempt);
            assertEquals(Protocol.ACTION_REGISTER, ar.action, "register error keeps register action");
            assertEquals(3 - attempt, ar.remainingAttempts, "shared attempts after register failure " + attempt);
            if (attempt < 3) {
                ch = awaitRotated(beforeSubmit);
                assertEquals(disconnectsBefore, bridge.disconnects.size(), "no kick before the 3rd register failure");
                assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
            }
        }
        pumpUntil(() -> bridge.disconnects.size() > disconnectsBefore, 5000);
        int arIdx = -1;
        int kickIdx = -1;
        for (int i = from; i < bridge.sent.size(); i++) {
            if (bridge.sent.get(i).type == Protocol.S2C_AUTH_RESULT) {
                arIdx = i;
            }
            if (bridge.sent.get(i).type == Protocol.S2C_KICK) {
                kickIdx = i;
            }
        }
        assertTrue(arIdx >= 0, "third failure still sends normal AuthResult error");
        assertTrue(kickIdx > arIdx, "normal error feedback precedes KICK(25)");
        Messages.AuthResult third = ProtocolCodec.parseAuthResult(bridge.sent.get(arIdx).frame);
        assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, third.code);
        assertEquals(0, third.remainingAttempts);
        Messages.Kick kick = ProtocolCodec.parseKick(bridge.sent.get(kickIdx).frame);
        assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS, kick.reason);
        String text = I18n.stripFormatting(bridge.disconnects.get(bridge.disconnects.size() - 1));
        assertTrue(text.contains("Too many failed password attempts"), "localized kick message: " + text);
        assertEquals(disconnectsBefore + 1, bridge.disconnects.size(), "exactly one disconnect");
        manager.tick();
        assertEquals(disconnectsBefore + 1, bridge.disconnects.size(), "closed session must not kick again");
    }

    @Test
    void twoFailedRegistrationsThenValidRegisterSucceeds() throws Exception {
        SecureRandom rnd = new SecureRandom();
        Messages.Challenge ch = joinAndGetChallenge();
        sayHello();
        int disconnectsBefore = bridge.disconnects.size();
        for (int attempt = 1; attempt <= 2; attempt++) {
            int beforeSubmit = bridge.sent.size();
            Thread.sleep(820);
            Messages.AuthResult ar = submit(Protocol.ACTION_REGISTER, ch, "abc", (rnd.nextLong() & Long.MAX_VALUE) | 1L);
            assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, ar.code);
            assertEquals(3 - attempt, ar.remainingAttempts);
            ch = awaitRotated(beforeSubmit);
        }
        Thread.sleep(820);
        Messages.AuthResult ok = submit(Protocol.ACTION_REGISTER, ch, password, (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(0, ok.code, "valid register after two failures succeeds");
        assertEquals(Protocol.ACTION_REGISTER, ok.action);
        assertEquals(0xFF, ok.remainingAttempts, "success resets the shared budget sentinel");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 3000);
        assertEquals(disconnectsBefore, bridge.disconnects.size(), "no kick after successful register");
    }

    @Test
    void oneFailedLoginPlusTwoFailedRegistrationsKick() throws Exception {
        joinAndGetChallenge();
        sayHello();
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED, 8000);
        int disconnectsBefore = bridge.disconnects.size();
        int from = bridge.sent.size();
        Thread.sleep(820);
        final int chats1 = bridge.chats.size();
        manager.handleSelfCommand(uuid, "login", "WrongPass!2345");
        pumpUntil(() -> bridge.chats.size() > chats1, 10000);
        assertEquals(disconnectsBefore, bridge.disconnects.size(), "one login failure must not kick");
        Thread.sleep(820);
        final int chats2 = bridge.chats.size();
        manager.handleSelfCommand(uuid, "register", "abc abc");
        pumpUntil(() -> bridge.chats.size() > chats2, 10000);
        assertEquals(disconnectsBefore, bridge.disconnects.size(), "two total failures must not kick");
        Thread.sleep(820);
        manager.handleSelfCommand(uuid, "register", "abc abc");
        pumpUntil(() -> bridge.disconnects.size() > disconnectsBefore, 10000);
        Messages.Kick kick = ProtocolCodec.parseKick(last(Protocol.S2C_KICK, from).frame);
        assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS, kick.reason);
        String allChats = I18n.stripFormatting(String.join("\n", bridge.chats));
        assertTrue(allChats.contains("Incorrect password."), "failed login gets its error line: " + allChats);
        assertTrue(allChats.contains("already registered"), "failed register gets its error line: " + allChats);
        String text = I18n.stripFormatting(bridge.disconnects.get(bridge.disconnects.size() - 1));
        assertTrue(text.contains("Too many failed password attempts"), "kick message: " + text);
        assertTrue(!allChats.contains(password) && !allChats.contains("WrongPass!2345"), "no password echoed");
    }

    @Test
    void rateLimitedRegisterAttemptDoesNotConsumeSharedBudget() throws Exception {
        SecureRandom rnd = new SecureRandom();
        Messages.Challenge ch = joinAndGetChallenge();
        sayHello();
        Thread.sleep(820);
        int disconnectsBefore = bridge.disconnects.size();
        int beforeSubmit = bridge.sent.size();
        Messages.AuthResult first = submit(Protocol.ACTION_REGISTER, ch, "abc", (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, first.code);
        assertEquals(2, first.remainingAttempts);
        ch = awaitRotated(beforeSubmit);
        Messages.AuthResult limited = submit(Protocol.ACTION_REGISTER, ch, "abc", (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(ResultCode.ERR_RATE_LIMITED, limited.code, "second immediate submit is rate-limited");
        assertEquals(2, limited.remainingAttempts, "non-counted RATE_LIMITED must not consume the shared budget");
        assertEquals(disconnectsBefore, bridge.disconnects.size(), "rate limit must not kick");
        Thread.sleep(820);
        Messages.AuthResult again = submit(Protocol.ACTION_REGISTER, ch, "abc", (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, again.code);
        assertEquals(1, again.remainingAttempts, "next counted failure continues from the untouched budget");
    }

    @Test
    void registerFailureCodeClassificationMatchesSpec() throws Exception {
        java.lang.reflect.Method m = AuthManager.class.getDeclaredMethod("registerFailureCounts", int.class);
        m.setAccessible(true);
        for (int code : new int[]{ResultCode.ERR_PASSWORD_TOO_SHORT, ResultCode.ERR_PASSWORD_TOO_LONG,
                ResultCode.ERR_PASSWORD_CHARSET, ResultCode.ERR_PASSWORD_EQUALS_USERNAME, ResultCode.ERR_PASSWORD_WEAK,
                ResultCode.ERR_CONFIRM_MISMATCH, ResultCode.ERR_USERNAME_MISMATCH, ResultCode.ERR_ALREADY_REGISTERED,
                ResultCode.ERR_REGISTER_DISABLED, ResultCode.ERR_REGISTER_IP_LIMIT}) {
            assertTrue((Boolean) m.invoke(null, code), "counted register failure " + ResultCode.name(code));
        }
        for (int code : new int[]{ResultCode.ERR_INVALID_PASSWORD, ResultCode.ERR_NOT_REGISTERED,
                ResultCode.ERR_RATE_LIMITED, ResultCode.ERR_REQUEST_IN_FLIGHT, ResultCode.ERR_SERVER_BUSY,
                ResultCode.ERR_PREAUTH_DENIED, ResultCode.ERR_IDENTITY_CONFLICT, ResultCode.ERR_STORAGE_UNAVAILABLE,
                ResultCode.ERR_INTERNAL, ResultCode.ERR_TOO_MANY_ATTEMPTS, ResultCode.ERR_IDLE_TIMEOUT,
                ResultCode.ERR_BAD_REQUEST, ResultCode.ERR_UNSUPPORTED_ACTION, ResultCode.ERR_INVALID_STATE}) {
            assertTrue(!((Boolean) m.invoke(null, code)), "non-counted code " + ResultCode.name(code));
        }
    }
}
