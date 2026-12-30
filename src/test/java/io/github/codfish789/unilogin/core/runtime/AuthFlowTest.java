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
import io.github.codfish789.unilogin.core.password.PasswordHasher;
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
        final java.util.Set<UUID> additionalOnline = java.util.concurrent.ConcurrentHashMap.newKeySet();
        final List<Sent> sent = new CopyOnWriteArrayList<>();
        final List<String> chats = new CopyOnWriteArrayList<>();
        final List<String> disconnects = new CopyOnWriteArrayList<>();
        final List<String> titleStarts = new CopyOnWriteArrayList<>();
        final List<String> customTitleStarts = new CopyOnWriteArrayList<>();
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
            return uuid.equals(playerId) || additionalOnline.contains(playerId);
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
        public void customTitleStart(UUID playerId, String titleLegacy, String subtitleLegacy,
                                     int fadeIn, int stay, int fadeOut) {
            customTitleStarts.add(titleLegacy + "|" + subtitleLegacy + "|" + stay);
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
    private Config.Storage storageCfg;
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
        storageCfg = st;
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
        sayHello(Protocol.UI_MODE_CHAT);
    }

    private void sayHello(int preferred) throws Exception {
        int from = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", preferred, "1.0.0"));
        pumpUntil(() -> last(Protocol.S2C_MODE_STATE, from) != null, 3000);
    }

    private int countFrames(int type, int from) {
        int n = 0;
        for (int i = from; i < bridge.sent.size(); i++) {
            if (bridge.sent.get(i).type == type) {
                n++;
            }
        }
        return n;
    }

    private void useUiConfig(String loginMode, boolean showTitle, boolean showChat, String titleText, String chatText,
                             int interval, String display, String announcement) throws Exception {
        Path cf = tmp.resolve("ui-login-config.json");
        Files.write(cf, ConfigLoader.toPrettyJson(Config.defaults()).getBytes(StandardCharsets.UTF_8));
        com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(
                new String(Files.readAllBytes(cf), StandardCharsets.UTF_8)).getAsJsonObject();
        com.google.gson.JsonObject ui = root.getAsJsonObject("ui");
        ui.addProperty("loginMode", loginMode);
        com.google.gson.JsonObject cl = new com.google.gson.JsonObject();
        cl.addProperty("showTitle", showTitle);
        cl.addProperty("showChat", showChat);
        cl.addProperty("titleText", titleText);
        cl.addProperty("chatText", chatText);
        ui.add("chatLogin", cl);
        if (interval >= 0) {
            root.getAsJsonObject("protocol").addProperty("chatReminderIntervalSeconds", interval);
        }
        if (display != null) {
            root.getAsJsonObject("protocol").addProperty("chatReminderDisplay", display);
        }
        if (announcement != null) {
            root.getAsJsonObject("language").addProperty("serverAnnouncement", announcement);
        }
        Files.write(cf, root.toString().getBytes(StandardCharsets.UTF_8));
        Config loaded = ConfigLoader.loadInitial(cf).config;
        Config cfg = loaded.withStorage(storageCfg);
        if (manager != null) {
            manager.kickAllUnauthenticatedForShutdown();
            manager.shutdown();
            manager.closeAudit();
        }
        bridge = new FakeBridge(uuid, name);
        audit = new AuditLog(tmp, true, "logs/unilogin-audit.log", "NONE", 20, 30);
        manager = new AuthManager(cfg, tmp.resolve("config.json"), tmp, new I18n("en_us", tmp, null), audit, storage,
                bridge);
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
    void chatThirdWrongPasswordKicksWithTooManyAttempts() throws Exception {
        // Register via the no-client chat path (auto-login), then log out to get the Login form.
        joinAndGetChallenge();
        sayHello();
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED, 8000);

        String wrong = "WrongPass!2345";
        int from = bridge.sent.size();
        int disconnectsBefore = bridge.disconnects.size();
        for (int attempt = 1; attempt <= 3; attempt++) {
            final int chatsBefore = bridge.chats.size();
            Thread.sleep(820); // minSubmitIntervalMs default 750
            manager.handleSelfCommand(uuid, "login", wrong);
            if (attempt < 3) {
                pumpUntil(() -> bridge.chats.size() > chatsBefore, 10000);
                assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid),
                        "still locked after wrong attempt " + attempt);
                assertEquals(disconnectsBefore, bridge.disconnects.size(), "no kick before the third failure");
            }
        }

        // Third wrong password: the chat path must disconnect with KICK(ERR_TOO_MANY_ATTEMPTS=25)
        // and the localized "too many attempts" message. Regression: the generic terminal block
        // used to swallow this case and close the session without any kick.
        pumpUntil(() -> bridge.disconnects.size() > disconnectsBefore, 10000);
        Messages.Kick kick = ProtocolCodec.parseKick(last(Protocol.S2C_KICK, from).frame);
        assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS, kick.reason);
        String text = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(
                bridge.disconnects.get(bridge.disconnects.size() - 1));
        assertTrue(text.contains("Too many failed password attempts"), "kick message: " + text);
        String allChats = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(String.join("\n", bridge.chats));
        assertTrue(allChats.contains("Incorrect password."), "each wrong attempt still gets the short failure line");
        assertTrue(!allChats.contains(wrong) && !allChats.contains(password), "no password ever echoed to chat");
    }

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
        String firstTitlePlain = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(firstTitle);
        assertTrue(firstTitlePlain.contains("/register <password> <confirm>"), "subtitle carries the command hint only: " + firstTitlePlain);
        assertTrue(!firstTitlePlain.contains("{seconds}") && !firstTitlePlain.contains("秒") && !firstTitlePlain.contains(" · "),
                "subtitle must not carry a countdown / seconds: " + firstTitlePlain);
        assertTrue(firstTitle.endsWith("|1000000"), "title fade uses huge stay (persistent)");
        assertEquals(1, bridge.titleActionbars.size(), "initial persistent title also sends the actionbar");
        String firstBar = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(bridge.titleActionbars.get(0));
        assertTrue(firstBar.contains("Time left:") && firstBar.contains("Attempts left: 3"),
                "actionbar shows countdown + real attempts (3): " + firstBar);
        int firstBarSeconds = actionbarSeconds(firstBar);
        assertTrue(firstBarSeconds >= 1 && firstBarSeconds <= 60, "actionbar seconds 1..60: " + firstBar);
        assertTrue(bridge.titleSubs.isEmpty(), "no separate per-second subtitle refresh exists anymore");

        // Per-second countdown refresh: after >1s an actionbar-only update is sent; title/subtitle
        // are NOT resent and the title fade is not reset. Attempts remain the real server value 3.
        Thread.sleep(1100);
        manager.tick();
        pumpUntil(() -> bridge.titleActionbars.size() >= 2, 2000);
        assertEquals(1, bridge.titleStarts.size(), "only the actionbar is refreshed; title/fade not re-sent");
        assertTrue(bridge.titleSubs.isEmpty(), "subtitle is static command text and is never refreshed per second");
        String bar2 = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(
                bridge.titleActionbars.get(bridge.titleActionbars.size() - 1));
        int secondBarSeconds = actionbarSeconds(bar2);
        assertTrue(secondBarSeconds < firstBarSeconds, "actionbar countdown ticks down: " + firstBar + " -> " + bar2);
        assertTrue(bar2.contains("Attempts left: 3"), "actionbar attempts are the real server value: " + bar2);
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
        assertTrue(barsAfterAuth >= 1, "actionbar was sent during the locked episode");
        Thread.sleep(1100);
        manager.tick();
        assertEquals(startsAfterAuth, bridge.titleStarts.size(), "no persistent title after authentication");
        assertEquals(barsAfterAuth, bridge.titleActionbars.size(), "no actionbar refresh after authentication");
        assertTrue(bridge.titleSubs.isEmpty(), "no subtitle refresh after authentication");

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
        String loginTitlePlain = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(loginTitle);
        assertTrue(loginTitlePlain.contains("/login <password>") && !loginTitlePlain.contains("{seconds}"),
                "Login subtitle is the command hint only: " + loginTitlePlain);
        String loginBar = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(
                bridge.titleActionbars.get(bridge.titleActionbars.size() - 1));
        assertTrue(loginBar.contains("Time left:") && loginBar.contains("Attempts left: 3"),
                "relock re-shows the actionbar with the fresh episode's attempts=3: " + loginBar);
        int barsBeforeLoginTick = bridge.titleActionbars.size();
        Thread.sleep(1100);
        manager.tick();
        assertTrue(bridge.titleActionbars.size() > barsBeforeLoginTick, "Login actionbar countdown refreshes every second");
        assertTrue(bridge.titleSubs.isEmpty(), "Login subtitle never refreshes per second");

        // Late ClientSettings / locale change: refresh the WHOLE reminder group (title + command
        // subtitle + actionbar) in the new locale, without touching authDeadline/attempts or chat.
        int startsBeforeLocale = bridge.titleStarts.size();
        int barsBeforeLocale = bridge.titleActionbars.size();
        int chatsBeforeLocale = bridge.chats.size();
        manager.onLocaleUpdate(uuid, "zh_cn");
        assertEquals(startsBeforeLocale + 1, bridge.titleStarts.size(), "late locale re-sends title+subtitle");
        String zhBar = io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(
                bridge.titleActionbars.get(bridge.titleActionbars.size() - 1));
        assertTrue(bridge.titleActionbars.size() == barsBeforeLocale + 1, "late locale re-sends the actionbar");
        assertTrue(zhBar.contains("剩余时间：") && zhBar.contains("剩余次数：3"),
                "late locale actionbar is fully localized (zh_cn) and keeps real attempts: " + zhBar);
        assertTrue(actionbarSeconds(zhBar) >= 1, "late locale actionbar keeps the countdown");
        String zhTitle = bridge.titleStarts.get(bridge.titleStarts.size() - 1);
        assertTrue(zhTitle.contains("注册") || zhTitle.contains("登录"),
                "late locale title word is localized: " + zhTitle);
        assertEquals(chatsBeforeLocale, bridge.chats.size(), "late locale refresh sends no extra chat/guide");
        // A second identical ClientSettings/locale report must NOT resend anything.
        manager.onLocaleUpdate(uuid, "zh_cn");
        assertEquals(startsBeforeLocale + 1, bridge.titleStarts.size(), "unchanged locale is a no-op");
        // Reset to en_us for the remaining (chat reminder) assertions.
        manager.onLocaleUpdate(uuid, "en_us");
        assertTrue(bridge.titleStarts.size() >= startsBeforeLocale + 2, "locale reset re-sends in en_us");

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
        assertTrue(reminder.startsWith("[UniLogin]") && reminder.contains("/login")
                        && reminder.matches(".*\\(\\d+s left\\).*"),
                "display=chat sends a single-line short reminder with countdown: " + reminder);
        assertEquals(startsBeforeReload, bridge.titleStarts.size(), "chat display never starts a title");
    }

    /** Extracts the integer N from the actionbar's "N s" / "N 秒" countdown. */
    private static int actionbarSeconds(String legacy) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*(?:s|秒)").matcher(legacy);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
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

    @Test
    void forcedGuiModeOverridesHelloPrefAndRejectsChatSwitch() throws Exception {
        useUiConfig("GUI", true, true, "", "", 10, "title", "");
        Messages.Challenge ch = joinAndGetChallenge();
        assertEquals(Protocol.UI_MODE_GUI, ch.defaultUiMode, "Challenge.defaultUiMode forced to GUI");
        int from = bridge.sent.size();
        sayHello(Protocol.UI_MODE_CHAT); // client preference must be ignored
        assertEquals(1, countFrames(Protocol.S2C_MODE_STATE, from));
        Messages.ModeState ms = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, from).frame);
        assertEquals(Protocol.UI_MODE_GUI, ms.mode);
        assertEquals(1, ms.guiOpen);
        assertEquals(Protocol.REASON_SERVER_DEFAULT, ms.reason, "forced mode reason is SERVER_DEFAULT");
        assertEquals(1, countFrames(Protocol.S2C_OPEN_GUI, from));
        assertEquals(Protocol.GUI_REASON_INITIAL, ProtocolCodec.parseOpenGui(last(Protocol.S2C_OPEN_GUI, from).frame).reason);
        assertTrue(bridge.chats.isEmpty(), "no chat guide in forced GUI entry");
        // ModeSwitch(CHAT) is rejected: no CHAT ModeState, immediate GUI re-open without cooldown.
        int sw = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_MODE_SWITCH, ProtocolCodec.modeSwitch(Protocol.UI_MODE_CHAT));
        pumpUntil(() -> countFrames(Protocol.S2C_OPEN_GUI, sw) >= 1, 3000);
        Messages.ModeState msw = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, sw).frame);
        assertEquals(Protocol.UI_MODE_GUI, msw.mode, "forced GUI keeps GUI on CHAT switch");
        assertEquals(Protocol.REASON_SERVER_DEFAULT, msw.reason);
        assertEquals(1, countFrames(Protocol.S2C_OPEN_GUI, sw));
        assertEquals(Protocol.GUI_REASON_CLIENT_REQUEST, ProtocolCodec.parseOpenGui(last(Protocol.S2C_OPEN_GUI, sw).frame).reason);
        assertTrue(bridge.chats.isEmpty(), "rejected CHAT switch must not send a chat guide");
        for (int i = sw; i < bridge.sent.size(); i++) {
            Sent sent = bridge.sent.get(i);
            if (sent.type == Protocol.S2C_MODE_STATE) {
                assertTrue(ProtocolCodec.parseModeState(sent.frame).mode != Protocol.UI_MODE_CHAT, "no CHAT ModeState");
            }
        }
    }

    @Test
    void forcedChatModeIsAuthoritativeAcrossHelloSwitchCommandsAndReauth() throws Exception {
        useUiConfig("CHAT", true, true, "", "", 10, "title", "");
        Messages.Challenge ch = joinAndGetChallenge();
        assertEquals(Protocol.UI_MODE_CHAT, ch.defaultUiMode, "Challenge.defaultUiMode forced to CHAT");
        int from = bridge.sent.size();
        sayHello(Protocol.UI_MODE_GUI); // client preference must be ignored
        Messages.ModeState ms = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, from).frame);
        assertEquals(Protocol.UI_MODE_CHAT, ms.mode);
        assertEquals(0, ms.guiOpen);
        assertEquals(Protocol.REASON_SERVER_DEFAULT, ms.reason);
        assertEquals(0, countFrames(Protocol.S2C_OPEN_GUI, 0), "forced CHAT sends no OpenGui");
        assertTrue(!bridge.chats.isEmpty(), "forced CHAT sends the first chat guide");
        assertTrue(bridge.chats.get(0).contains("/login") || bridge.chats.get(0).contains("/register"), "guide content: " + bridge.chats);
        assertTrue(!bridge.chats.get(0).contains("Window login"), "forced CHAT builtin guide has no Window login button: " + bridge.chats.get(0));
        // ModeSwitch(GUI) is rejected with ModeState(CHAT,false,SERVER_DEFAULT), never OpenGui.
        int sw = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_MODE_SWITCH, ProtocolCodec.modeSwitch(Protocol.UI_MODE_GUI));
        pumpUntil(() -> countFrames(Protocol.S2C_MODE_STATE, sw) >= 1, 3000);
        Messages.ModeState msw = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, sw).frame);
        assertEquals(Protocol.UI_MODE_CHAT, msw.mode);
        assertEquals(0, msw.guiOpen);
        assertEquals(Protocol.REASON_SERVER_DEFAULT, msw.reason);
        assertEquals(0, countFrames(Protocol.S2C_OPEN_GUI, sw));
        // /login gui and /unilogin gui both return the new localized rejection, never OpenGui.
        int chats0 = bridge.chats.size();
        int cmdFrom = bridge.sent.size();
        manager.handleSelfCommand(uuid, "login", "gui");
        pumpUntil(() -> bridge.chats.size() > chats0, 3000);
        String disabled = I18n.stripFormatting(bridge.chats.get(bridge.chats.size() - 1));
        assertTrue(disabled.contains("Window login is disabled by the server"), "disabled message: " + disabled);
        int chats1 = bridge.chats.size();
        manager.handleAdminCommand(new AuthManager.Actor(uuid, name, "203.0.113.50", false, 0), "gui");
        pumpUntil(() -> bridge.chats.size() > chats1, 3000);
        String disabled2 = I18n.stripFormatting(bridge.chats.get(bridge.chats.size() - 1));
        assertTrue(disabled2.contains("Window login is disabled by the server"), "unilogin gui disabled: " + disabled2);
        assertEquals(0, countFrames(Protocol.S2C_OPEN_GUI, cmdFrom), "gui commands must not open GUI in forced CHAT");
        // Register via chat, logout -> still CHAT reauth: no OpenGui, logout line preserved, challenge forced CHAT.
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        Thread.sleep(250);
        int chatsBeforeLogout = bridge.chats.size();
        int logoutFrom = bridge.sent.size();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED, 8000);
        pumpUntil(() -> last(Protocol.S2C_AUTH_CHALLENGE, logoutFrom) != null, 8000);
        Messages.Challenge re = ProtocolCodec.parseChallenge(last(Protocol.S2C_AUTH_CHALLENGE, logoutFrom).frame);
        assertEquals(Protocol.UI_MODE_CHAT, re.defaultUiMode, "reauth challenge remains forced CHAT");
        assertEquals(0, countFrames(Protocol.S2C_OPEN_GUI, 0), "forced CHAT never sends OpenGui, including reauth");
        assertEquals(chatsBeforeLogout + 1, bridge.chats.size(), "logout sends exactly one logout line and no extra guide: " + bridge.chats);
        String logoutLine = I18n.stripFormatting(bridge.chats.get(bridge.chats.size() - 1));
        assertTrue(logoutLine.contains("Logged out."), "logout feedback preserved: " + logoutLine);
    }

    @Test
    void forcedChatCustomTitleAndChatTextWithIntervalZero() throws Exception {
        useUiConfig("CHAT", true, true, "&6Hello {player}", "&eHi {player} {seconds}s {attempts} {min}-{max} {unknown}",
                0, "chat", "Welcome {player}");
        Messages.Challenge ch = joinAndGetChallenge();
        assertEquals("Welcome FlowTester", ch.welcome, "serverAnnouncement stays legacy/welcome when chatOn=true");
        sayHello(Protocol.UI_MODE_GUI);
        assertEquals(1, bridge.customTitleStarts.size(), "custom titleText bypasses brackets: " + bridge.titleStarts);
        assertTrue(bridge.customTitleStarts.get(0).startsWith("&6Hello FlowTester|"), "custom title rendered: " + bridge.customTitleStarts);
        assertTrue(bridge.customTitleStarts.get(0).contains("/register") , "builtin subtitle kept: " + bridge.customTitleStarts);
        assertTrue(bridge.customTitleStarts.get(0).endsWith("|1000000"), "persistent stay");
        assertTrue(!bridge.titleStarts.isEmpty() || !bridge.customTitleStarts.isEmpty());
        assertTrue(bridge.titleActionbars.size() >= 1, "actionbar present with interval=0");
        assertTrue(I18n.stripFormatting(bridge.titleActionbars.get(0)).contains("Time left:"), "builtin actionbar: " + bridge.titleActionbars);
        assertEquals(2, bridge.chats.size(), "announcement + first guide once: " + bridge.chats);
        String announce = I18n.stripFormatting(bridge.chats.get(0));
        assertTrue(announce.startsWith("[UniLogin]") && announce.contains("Welcome FlowTester"),
                "serverAnnouncement is delivered first: " + announce);
        String chat = I18n.stripFormatting(bridge.chats.get(1));
        assertTrue(chat.startsWith("[UniLogin]"), "standard prefix: " + chat);
        assertTrue(chat.contains("Hi FlowTester "), "player placeholder: " + chat);
        assertTrue(chat.contains(" 3 6-64 "), "attempts/min/max placeholders: " + chat);
        assertTrue(chat.contains("{unknown}"), "unknown placeholder stays literal: " + chat);
        assertTrue(!chat.contains("&e"), "color codes stripped in plain view");
        // interval=0: title/actionbar still refreshes, chat gets no periodic reminder.
        Thread.sleep(1150);
        manager.tick();
        assertTrue(bridge.titleActionbars.size() >= 2, "title actionbar refresh ignores interval=0");
        assertEquals(2, bridge.chats.size(), "interval=0 sends announcement once + only the first chat guide");
    }

    @Test
    void forcedChatSwitchesAreIndependent() throws Exception {
        // showTitle=false, showChat=true, interval=1: chat guide + periodic reminder, no title.
        useUiConfig("CHAT", false, true, "X", "", 1, "title", "Hello {player}");
        Messages.Challenge ch = joinAndGetChallenge();
        assertEquals("Hello FlowTester", ch.welcome, "announcement follows chatOn=true");
        sayHello(Protocol.UI_MODE_GUI);
        assertTrue(bridge.titleStarts.isEmpty() && bridge.customTitleStarts.isEmpty(), "showTitle=false sends no title");
        assertTrue(bridge.titleActionbars.isEmpty(), "showTitle=false sends no actionbar");
        assertEquals(2, bridge.chats.size(), "announcement + first guide: " + bridge.chats);
        Thread.sleep(1150);
        manager.tick();
        assertTrue(bridge.chats.size() >= 3, "interval>0 sends periodic chat reminder after announcement+guide: " + bridge.chats);
        String reminder = I18n.stripFormatting(bridge.chats.get(bridge.chats.size() - 1));
        assertTrue(reminder.contains("Please log in") || reminder.contains("Not registered yet"),
                "builtin reminder text: " + bridge.chats);
        // showTitle=true, showChat=false, interval=1: title/actionbar only, no chat/announcement.
        useUiConfig("CHAT", true, false, "", "", 1, "chat", "Hello {player}");
        Messages.Challenge ch2 = joinAndGetChallenge();
        assertEquals("", ch2.welcome, "showChat=false suppresses serverAnnouncement");
        sayHello(Protocol.UI_MODE_GUI);
        assertTrue(bridge.chats.isEmpty(), "showChat=false sends no guide/announcement: " + bridge.chats);
        assertTrue(!bridge.titleStarts.isEmpty() || !bridge.customTitleStarts.isEmpty(), "showTitle=true starts title");
        assertTrue(bridge.titleActionbars.size() >= 1);
        Thread.sleep(1150);
        manager.tick();
        assertTrue(bridge.chats.isEmpty(), "showChat=false sends no periodic chat reminder");
        assertTrue(bridge.titleActionbars.size() >= 2, "title continues refreshing independently of interval");
        // showTitle=false, showChat=false: neither channel.
        useUiConfig("CHAT", false, false, "X", "Y", 1, "title", "Hello {player}");
        Messages.Challenge ch3 = joinAndGetChallenge();
        assertEquals("", ch3.welcome, "showChat=false suppresses announcement");
        sayHello(Protocol.UI_MODE_GUI);
        assertTrue(bridge.chats.isEmpty(), "showChat=false: no chat line");
        assertTrue(bridge.titleStarts.isEmpty() && bridge.customTitleStarts.isEmpty(), "showTitle=false: no title");
        Thread.sleep(1150);
        manager.tick();
        assertTrue(bridge.chats.isEmpty() && bridge.titleActionbars.isEmpty(), "both channels off stay silent");
    }

    @Test
    void autoModeKeepsLegacyBehaviorAndIgnoresChatLogin() throws Exception {
        useUiConfig("AUTO", false, false, "&cCUSTOMTITLE", "&cCUSTOMCHAT", 10, "title", "Welcome {player}");
        Messages.Challenge ch = joinAndGetChallenge();
        assertEquals(Protocol.UI_MODE_GUI, ch.defaultUiMode, "AUTO defaultUiMode still drives challenge");
        assertEquals("Welcome FlowTester", ch.welcome, "legacy serverAnnouncement still sent under AUTO");
        int from = bridge.sent.size();
        sayHello(Protocol.UI_MODE_CHAT);
        assertEquals(Protocol.UI_MODE_CHAT, ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, from).frame).mode);
        assertEquals(0, countFrames(Protocol.S2C_OPEN_GUI, from));
        assertTrue(!bridge.chats.isEmpty(), "legacy chat guide still sent");
        assertTrue(bridge.chats.stream().noneMatch(c -> c.contains("CUSTOMCHAT")), "chatLogin.chatText ignored under AUTO");
        assertTrue(bridge.chats.stream().noneMatch(c -> c.contains("Welcome FlowTester")),
                "AUTO legacy does not send the forced-CHAT announcement chat line: " + bridge.chats);
        assertTrue(!bridge.titleStarts.isEmpty() || !bridge.titleActionbars.isEmpty(), "legacy display=title reminder still active");
        assertTrue(bridge.customTitleStarts.isEmpty(), "chatLogin.titleText ignored under AUTO");
        assertTrue(bridge.chats.stream().noneMatch(c -> c.contains("Window login")),
                "fresh REGISTER guide has no button in any mode: " + bridge.chats);
        // Rejoin the now-registered account with the legacy AUTO CHAT preference: the login-form
        // guide must keep the clickable [Window login] button (only forced CHAT hides it).
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        manager.onPlayerQuit(uuid);
        bridge.chats.clear();
        joinAndGetChallenge();
        sayHello(Protocol.UI_MODE_CHAT);
        assertTrue(bridge.chats.stream().anyMatch(c -> c.contains("Please log in")), "rejoin guide is LOGIN form: " + bridge.chats);
        assertTrue(bridge.chats.stream().anyMatch(c -> c.contains("Window login")),
                "AUTO legacy login-form guide keeps the Window login button: " + bridge.chats);
    }

    @Test
    void forcedChatAnnouncementSentOnceBeforeFirstGuide() throws Exception {
        useUiConfig("CHAT", true, true, "", "", 1, "title", "&eHello {player} from {prefix}server");
        joinAndGetChallenge();
        sayHello(Protocol.UI_MODE_GUI);
        assertEquals(2, bridge.chats.size(), "announcement must precede the first guide: " + bridge.chats);
        String ann = bridge.chats.get(0);
        assertTrue(ann.startsWith("&8[&bUniLogin&8]&r "), "standard chat prefix: " + ann);
        assertTrue(ann.contains("&eHello FlowTester from server"), "player replaced, {prefix} empty, & codes kept: " + ann);
        assertTrue(!ann.contains("{player}") && !ann.contains("{prefix}"), "announcement placeholders resolved: " + ann);
        String guide = bridge.chats.get(1);
        assertTrue(guide.contains("/register") || guide.contains("/login"), "first guide follows announcement: " + guide);
        // A repeated guide (ModeSwitch CHAT) and a periodic reminder must not repeat the announcement.
        int sw = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_MODE_SWITCH, ProtocolCodec.modeSwitch(Protocol.UI_MODE_CHAT));
        pumpUntil(() -> countFrames(Protocol.S2C_MODE_STATE, sw) >= 1, 3000);
        Thread.sleep(1150);
        manager.tick();
        assertEquals(1, bridge.chats.stream().filter(c -> c.contains("Hello FlowTester")).count(),
                "announcement exactly once despite second guide + reminder: " + bridge.chats);
        // /logout reauth sends no first guide and must not repeat the announcement.
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        int logoutFrom = bridge.sent.size();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED, 8000);
        pumpUntil(() -> last(Protocol.S2C_AUTH_CHALLENGE, logoutFrom) != null, 8000);
        Thread.sleep(1100);
        manager.tick();
        assertEquals(1, bridge.chats.stream().filter(c -> c.contains("Hello FlowTester")).count(),
                "logout reauth must not repeat announcement: " + bridge.chats);
        // showChat=false: neither announcement nor guide.
        useUiConfig("CHAT", true, false, "", "", 1, "title", "Hello {player}");
        joinAndGetChallenge();
        sayHello(Protocol.UI_MODE_GUI);
        assertTrue(bridge.chats.isEmpty(), "showChat=false suppresses announcement and guide: " + bridge.chats);
    }

    /**
     * Regression: a REGISTER submit that races an account created after the player opened the
     * REGISTER form returns ERR_ALREADY_REGISTERED; the follow-up OpenGui must carry the LOGIN
     * form (not the stale REGISTER form), and the failure stays one counted attempt.
     */
    @Test
    void alreadyRegisteredRegisterOpensLoginForm() throws Exception {
        Messages.Challenge ch = joinAndGetChallenge();
        int helloFrom = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_GUI, "1.0.0"));
        pumpUntil(() -> last(Protocol.S2C_OPEN_GUI, helloFrom) != null, 3000);
        Messages.OpenGui initial = ProtocolCodec.parseOpenGui(last(Protocol.S2C_OPEN_GUI, helloFrom).frame);
        assertEquals(Protocol.FORM_REGISTER, initial.form, "fresh join opens the REGISTER form");

        // Account is created elsewhere while the player is still on the REGISTER form.
        Storage.NewAccount na = new Storage.NewAccount();
        na.usernameLower = name.toLowerCase(java.util.Locale.ROOT);
        na.usernameCanonical = name;
        na.uuid = null;
        na.offlineUuid = uuid.toString();
        na.authSource = "OFFLINE";
        na.passwordHash = PasswordHasher.hash(password.getBytes(StandardCharsets.UTF_8), 10);
        na.registerIp = "203.0.113.50";
        na.registerTime = System.currentTimeMillis();
        na.passwordUpdatedAt = na.registerTime;
        Storage.now(storage.insertAccount(na));

        int from = bridge.sent.size();
        SecureRandom rnd = new SecureRandom();
        Messages.AuthResult ar = submit(Protocol.ACTION_REGISTER, ch, password,
                (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(ResultCode.ERR_ALREADY_REGISTERED, ar.code, "existing account rejects REGISTER");
        assertEquals(2, ar.remainingAttempts, "already-registered is one counted register failure");
        pumpUntil(() -> last(Protocol.S2C_OPEN_GUI, from) != null, 3000);
        Messages.OpenGui reopened = ProtocolCodec.parseOpenGui(last(Protocol.S2C_OPEN_GUI, from).frame);
        assertEquals(Protocol.FORM_LOGIN, reopened.form,
                "ERR_ALREADY_REGISTERED must flip the server form to LOGIN before OpenGui");
    }

}
