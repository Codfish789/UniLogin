package io.github.codfish789.unilogin.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import com.google.gson.JsonObject;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.config.ConfigLoader;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.storage.Storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * UX_STANDARD 2026-12-25 actionbar clarification (real AuthManager + SQLite + fake clock):
 * persistent colored title + command-only subtitle + per-second actionbar overlay carrying the
 * countdown and the real remaining attempts; title mode applies on the vanilla/no-ClientHello
 * path too; a late locale change refreshes title + subtitle + actionbar together in the new
 * language; wrong chat /login attempts show 3 -> 2 -> 1 and the third failure clears + kicks 25.
 */
class ReminderFlowTest {
    @TempDir
    Path tmp;

    private static final long T0 = 1_000_000L;
    private static final int TIMEOUT_SECONDS = 60;
    private static final String NAME = "RemindUser";
    private static final UUID UUID_ = UUID.fromString(AuthManager.offlineUuid(NAME));
    private static final String PASSWORD = "E2ePass!2345";

    /** Recording bridge with a fake clock so reminder ticks are deterministic. */
    static final class RecordingBridge implements RuntimeBridge {
        long clock = T0;
        final List<AuthFlowTest.Sent> sent = new CopyOnWriteArrayList<>();
        final List<String> chats = new CopyOnWriteArrayList<>();
        final List<String> disconnects = new CopyOnWriteArrayList<>();
        final List<String> titles = new CopyOnWriteArrayList<>();
        final List<String> subtitles = new CopyOnWriteArrayList<>();
        final List<String> actionbars = new CopyOnWriteArrayList<>();
        final ConcurrentLinkedQueue<Runnable> main = new ConcurrentLinkedQueue<>();
        int clears;
        int lockHides;
        int metaRestores;
        int playerRestores;

        public long now() {
            return clock;
        }

        public void runOnMain(Runnable task) {
            main.add(task);
        }

        public void sendFrame(UUID playerId, int messageType, byte[] appFrame) {
            sent.add(new AuthFlowTest.Sent(messageType, appFrame));
        }

        public void chat(UUID playerId, String legacyText) {
            chats.add(legacyText);
        }

        public void disconnect(UUID playerId, String legacyText) {
            disconnects.add(legacyText);
        }

        public boolean isOnline(UUID playerId) {
            return UUID_.equals(playerId);
        }

        public UUID findOnlineUuid(String usernameLower) {
            return NAME.toLowerCase(java.util.Locale.ROOT).equals(usernameLower) ? UUID_ : null;
        }

        public int opLevel(UUID playerId) {
            return 0;
        }

        public String playerIp(UUID playerId) {
            return "203.0.113.50";
        }

        public boolean isIpConfirmed(UUID playerId) {
            return true;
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
        public void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
            titles.add(plainTitle);
            subtitles.add(subtitleLegacy);
        }

        @Override
        public void reminderSubtitle(UUID playerId, String subtitleLegacy) {
            subtitles.add(subtitleLegacy);
        }

        @Override
        public void reminderActionbar(UUID playerId, String legacyText) {
            actionbars.add(legacyText);
        }

        @Override
        public void clearReminderTitle(UUID playerId) {
            clears++;
        }

        @Override
        public void restorePlayerList(UUID playerId) {
            playerRestores++;
        }

        @Override
        public void lockHideMetadata(UUID playerId) {
            lockHides++;
        }

        @Override
        public void restoreScoreboardAndBossBars(UUID playerId) {
            metaRestores++;
        }
    }

    private RecordingBridge bridge;
    private AuthManager manager;
    private Storage storage;
    private AuditLog audit;
    private I18n i18n;

    @BeforeEach
    void setUp() throws Exception {
        Config base = Config.defaults();
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(tmp.resolve("remind.db").toString(), 5000, "NORMAL", 1000),
                base.storage.h2, base.storage.jdbc, base.storage.pool, base.storage.writeQueue, 10000, 24,
                base.storage.reconnect);
        Config cfg = base.withStorage(st);
        i18n = new I18n("en_us", tmp, null);
        storage = new Storage(cfg, tmp);
        storage.open();
        audit = new AuditLog(tmp, true, "logs/unilogin-audit.log", "NONE", 20, 30);
        bridge = new RecordingBridge();
        manager = new AuthManager(cfg, tmp.resolve("config.json"), tmp, i18n, audit, storage, bridge);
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

    // ------------------------------------------------------------------ helpers

    private static String plain(String legacy) {
        return I18n.stripFormatting(legacy);
    }

    private boolean chatContains(String needle) {
        for (String c : bridge.chats) {
            if (plain(c).contains(needle)) {
                return true;
            }
        }
        return false;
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

    private void drain() {
        Runnable r;
        while ((r = bridge.main.poll()) != null) {
            r.run();
        }
    }

    private void advance(long ms) {
        bridge.clock += ms;
    }

    /** One server tick at the current fake-clock time. */
    private void tick() {
        manager.tick();
        drain();
    }

    private boolean hasFrame(int type, int fromIndex) {
        for (int i = fromIndex; i < bridge.sent.size(); i++) {
            if (bridge.sent.get(i).type == type) {
                return true;
            }
        }
        return false;
    }

    private int countFrames(int type) {
        int n = 0;
        for (AuthFlowTest.Sent s : bridge.sent) {
            if (s.type == type) {
                n++;
            }
        }
        return n;
    }

    private void joinAndAwaitChallenge() throws Exception {
        int from = bridge.sent.size();
        manager.onPlayerJoin(UUID_, NAME, UUID_, false, false);
        pumpUntil(() -> hasFrame(Protocol.S2C_AUTH_CHALLENGE, from), 8000);
    }

    private void helloChat(String locale) throws Exception {
        int from = bridge.sent.size();
        manager.handleClientFrame(UUID_, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello(locale, Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> hasFrame(Protocol.S2C_MODE_STATE, from), 3000);
        drain();
    }

    private String enSubtitleRegister() {
        return i18n.text("en_us", "unilogin.reminder.subtitle.register");
    }

    private String enActionbar(int seconds, int attempts) {
        return i18n.text("en_us", "unilogin.reminder.actionbar", "seconds", seconds, "attempts", attempts);
    }

    private String zhActionbar(int seconds, int attempts) {
        return i18n.text("zh_cn", "unilogin.reminder.actionbar", "seconds", seconds, "attempts", attempts);
    }

    // ------------------------------------------------------------------ tests

    @Test
    void titleModeSendsPersistentTitleCommandSubtitleAndPerSecondActionbarThenClearsOnGui() throws Exception {
        joinAndAwaitChallenge();
        helloChat("en_us");

        // Initial chat guide stays the single short /register line; no /login on the Register form.
        assertEquals(1, bridge.chats.size(), "exactly one initial chat guide");
        assertTrue(plain(bridge.chats.get(0)).contains("/register"));
        assertFalse(plain(bridge.chats.get(0)).contains("/login"));
        assertEquals("Register", bridge.titles.get(bridge.titles.size() - 1), "big title = Register (not UniLogin)");
        assertEquals(enSubtitleRegister(), bridge.subtitles.get(bridge.subtitles.size() - 1));
        String subPlain = plain(bridge.subtitles.get(bridge.subtitles.size() - 1));
        assertFalse(subPlain.contains("{seconds}") || subPlain.matches(".*\\d.*"),
                "subtitle must be command-only (no countdown): " + subPlain);
        assertTrue(subPlain.contains("/register") && subPlain.contains("<password>") && subPlain.contains("<confirm>"));
        assertEquals(enActionbar(60, 3), bridge.actionbars.get(bridge.actionbars.size() - 1),
                "actionbar shows countdown AND real attempts on the Register form too");
        assertEquals(1, bridge.titles.size());

        // Per-second refresh: ONLY the actionbar is re-sent; neither the persistent title nor the
        // static command-only subtitle is re-sent every second (UX 2026-12-25).
        int subsInitial = bridge.subtitles.size();
        advance(1000);
        tick();
        assertEquals(enActionbar(59, 3), bridge.actionbars.get(bridge.actionbars.size() - 1));
        assertEquals(1, bridge.titles.size(), "title fade must not be reset every second");
        assertEquals(subsInitial, bridge.subtitles.size(), "static command subtitle must not be re-sent every second");
        advance(1000);
        tick();
        assertEquals(enActionbar(58, 3), bridge.actionbars.get(bridge.actionbars.size() - 1));
        assertEquals(1, bridge.titles.size());
        assertEquals(subsInitial, bridge.subtitles.size());

        // Late ClientSettings / language change: title + subtitle + actionbar ALL switch to zh_cn.
        manager.onLocaleUpdate(UUID_, "zh_cn");
        tick();
        assertEquals("注册", bridge.titles.get(bridge.titles.size() - 1), "title refreshed in the new locale");
        assertEquals(i18n.text("zh_cn", "unilogin.reminder.subtitle.register"),
                bridge.subtitles.get(bridge.subtitles.size() - 1), "subtitle refreshed in the new locale");
        assertEquals(zhActionbar(58, 3), bridge.actionbars.get(bridge.actionbars.size() - 1),
                "actionbar refreshed in the new locale");
        int titlesAfterLocale = bridge.titles.size();
        int subsAfterLocale = bridge.subtitles.size();
        // Repeating the same locale is a no-op.
        manager.onLocaleUpdate(UUID_, "zh_cn");
        tick();
        assertEquals(titlesAfterLocale, bridge.titles.size());
        assertEquals(subsAfterLocale, bridge.subtitles.size());
        // Next second: only the actionbar refreshes; title and static subtitle are not reset.
        advance(1000);
        tick();
        assertEquals(titlesAfterLocale, bridge.titles.size());
        assertEquals(subsAfterLocale, bridge.subtitles.size(), "locale-refreshed subtitle stays until next locale change");
        assertEquals(zhActionbar(57, 3), bridge.actionbars.get(bridge.actionbars.size() - 1));

        // Opening the GUI clears title + actionbar and stops the reminder.
        int clearsBefore = bridge.clears;
        int opensBefore = countFrames(Protocol.S2C_OPEN_GUI);
        manager.handleSelfCommand(UUID_, "login", "gui");
        pumpUntil(() -> countFrames(Protocol.S2C_OPEN_GUI) > opensBefore && bridge.clears > clearsBefore, 3000);
        int actionsAfterGui = bridge.actionbars.size();
        int titlesAfterGui = bridge.titles.size();
        int subsAfterGui = bridge.subtitles.size();
        advance(1000);
        tick();
        assertEquals(actionsAfterGui, bridge.actionbars.size(), "no actionbar after the GUI opened");
        assertEquals(titlesAfterGui, bridge.titles.size(), "no title after the GUI opened");
        assertEquals(subsAfterGui, bridge.subtitles.size());
    }

    @Test
    void vanillaNoHelloPathGetsPersistentTitleSubtitleAndActionbarAfterGrace() throws Exception {
        joinAndAwaitChallenge();
        // No ClientHello at all: before the grace deadline nothing is sent.
        tick();
        assertTrue(bridge.chats.isEmpty());
        assertTrue(bridge.titles.isEmpty());
        assertTrue(bridge.actionbars.isEmpty());

        // Grace deadline = noClientGraceTicks(40) * 50ms = 2000ms. At +2100ms the guide starts.
        advance(2100);
        tick();
        assertEquals(1, bridge.chats.size(), "single initial guide for vanilla/no-mod player");
        String guide = plain(bridge.chats.get(0));
        assertTrue(guide.contains("/register"), guide);
        assertFalse(guide.contains("/login"), "unregistered vanilla player is not told to /login");
        assertEquals("Register", bridge.titles.get(bridge.titles.size() - 1));
        assertEquals(enSubtitleRegister(), bridge.subtitles.get(bridge.subtitles.size() - 1));
        assertEquals(enActionbar(58, 3), bridge.actionbars.get(bridge.actionbars.size() - 1),
                "vanilla path gets the actionbar too (58s at +2.1s)");

        advance(1000);
        tick();
        assertEquals(enActionbar(57, 3), bridge.actionbars.get(bridge.actionbars.size() - 1),
                "vanilla actionbar ticks down every second");
        assertEquals(1, bridge.titles.size(), "vanilla title is persistent (not re-sent every second)");
        assertEquals(1, bridge.chats.size(), "no chat-spam on the title display path");

        // Late locale change on the vanilla path refreshes all three reminder parts.
        manager.onLocaleUpdate(UUID_, "zh_cn");
        tick();
        assertEquals("注册", bridge.titles.get(bridge.titles.size() - 1));
        assertEquals(i18n.text("zh_cn", "unilogin.reminder.subtitle.register"),
                bridge.subtitles.get(bridge.subtitles.size() - 1));
        assertEquals(zhActionbar(57, 3), bridge.actionbars.get(bridge.actionbars.size() - 1));
        assertEquals(1, bridge.chats.size(), "locale refresh never adds chat lines");
    }

    @Test
    void chatLogoutShowsLoginTitleAndWrongLoginAttemptsTick321ThenThirdKicks25() throws Exception {
        joinAndAwaitChallenge();
        helloChat("en_us");
        assertEquals(1, bridge.titles.size());

        // Register with auto-login via chat command (chat path, real hashing/storage).
        advance(1000);
        tick();
        manager.handleSelfCommand(UUID_, "register", PASSWORD + " " + PASSWORD);
        pumpUntil(() -> manager.getAuthState(UUID_) == AuthState.AUTHENTICATED, 15000);
        assertTrue(bridge.clears >= 1, "authentication clears the reminder title/actionbar");

        // /logout in CHAT mode re-shows the persistent Login reminder with real attempts = 3.
        int titlesBeforeLogout = bridge.titles.size();
        bridge.actionbars.clear();
        manager.handleSelfCommand(UUID_, "logout", "");
        pumpUntil(() -> manager.getAuthState(UUID_) == AuthState.UNAUTHENTICATED
                && bridge.titles.size() > titlesBeforeLogout, 10000);
        assertEquals("Login", bridge.titles.get(bridge.titles.size() - 1));
        assertEquals(i18n.text("en_us", "unilogin.reminder.subtitle.login"),
                bridge.subtitles.get(bridge.subtitles.size() - 1));
        String loginBar = plain(bridge.actionbars.get(bridge.actionbars.size() - 1));
        assertTrue(loginBar.contains("Time left:"), loginBar);
        assertTrue(loginBar.contains("Attempts left: 3"), "Login actionbar starts at the real 3 attempts: " + loginBar);
        assertTrue(bridge.chats.stream().anyMatch(c -> plain(c).contains("Logged out.")));

        // Wrong #1 and #2: real remaining attempts 3 -> 2 -> 1 shown on the actionbar, no kick yet.
        for (int i = 1; i <= 2; i++) {
            advance(1000);
            tick();
            bridge.chats.clear();
            manager.handleSelfCommand(UUID_, "login", "WrongPass!2345");
            pumpUntil(() -> chatContains("Incorrect password"), 15000);
            tick(); // applies the zeroed refresh deadline so the new attempts value shows immediately
            String bar = plain(bridge.actionbars.get(bridge.actionbars.size() - 1));
            int expectedAttempts = 3 - i;
            assertTrue(bar.contains("Attempts left: " + expectedAttempts),
                    "actionbar must show real remaining attempts " + expectedAttempts + ": " + bar);
            assertTrue(countFrames(Protocol.S2C_KICK) == 0, "no KICK before the third failure");
            assertTrue(bridge.disconnects.isEmpty(), "no disconnect before the third failure");
            assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(UUID_));
        }
        // Right before the third attempt the actionbar still shows 1 attempt left.
        assertTrue(plain(bridge.actionbars.get(bridge.actionbars.size() - 1)).contains("Attempts left: 1"));

        // Wrong #3: KICK 25 + exactly one disconnect; reminder cleared and no further actionbar.
        advance(1000);
        tick();
        bridge.chats.clear();
        int kicksBefore = countFrames(Protocol.S2C_KICK);
        int clearsBefore = bridge.clears;
        manager.handleSelfCommand(UUID_, "login", "WrongPass!2345");
        pumpUntil(() -> countFrames(Protocol.S2C_KICK) > kicksBefore && !bridge.disconnects.isEmpty(), 15000);
        Messages.Kick kick = ProtocolCodec.parseKick(bridge.sent.stream()
                .filter(s -> s.type == Protocol.S2C_KICK).reduce((a, b) -> b).get().frame);
        assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS, kick.reason, "third wrong /login must KICK 25");
        assertEquals(1, bridge.disconnects.size(), "exactly one disconnect");
        assertTrue(plain(bridge.disconnects.get(0)).contains("Too many"), "localized too-many message");
        assertTrue(bridge.clears > clearsBefore, "kick clears title + actionbar");
        assertFalse(manager.isAuthenticated(UUID_));

        int actionsAfterKick = bridge.actionbars.size();
        int titlesAfterKick = bridge.titles.size();
        advance(1000);
        tick();
        assertEquals(actionsAfterKick, bridge.actionbars.size(), "no actionbar after the kick");
        assertEquals(titlesAfterKick, bridge.titles.size(), "no title after the kick");
        for (String c : bridge.chats) {
            assertFalse(c.contains("WrongPass!2345"), "chat feedback never echoes the attempted password");
        }
    }

    @Test
    void defaultProtocolKeepsTitleModeAndInterval() {
        Config c = Config.defaults();
        assertEquals(10, c.protocol.chatReminderIntervalSeconds);
        assertEquals("title", c.protocol.chatReminderDisplay);
        assertEquals("void", c.protocol.isolationMode, "default isolation is the frozen void waiting room");
        JsonObject proto = ConfigLoader.toJson(c).getAsJsonObject("protocol");
        assertEquals("title", proto.get("chatReminderDisplay").getAsString());
        assertEquals(10, proto.get("chatReminderIntervalSeconds").getAsInt());
    }

    @Test
    void relockClearsMetadataAndAuthResyncsAcrossRepeatedCycles() throws Exception {
        // task-96 / Fabric task-91 parity: every /logout relock invokes the active metadata clear
        // (Team/Scoreboard/BossBar + Tab hide); every successful auth re-syncs player list and
        // scoreboard/bossbar metadata; repeated auth -> relock cycles keep doing both.
        joinAndAwaitChallenge();
        helloChat("en_us");
        advance(1000);
        tick();
        manager.handleSelfCommand(UUID_, "register", PASSWORD + " " + PASSWORD);
        pumpUntil(() -> manager.getAuthState(UUID_) == AuthState.AUTHENTICATED, 15000);
        assertEquals(1, bridge.metaRestores, "auth #1 restores scoreboard/team/bossbar metadata");
        assertEquals(1, bridge.playerRestores, "auth #1 restores full Tab list");
        assertEquals(0, bridge.lockHides, "no relock clear before the first /logout");

        for (int cycle = 1; cycle <= 3; cycle++) {
            if (cycle > 1) {
                advance(2000);
                tick();
                manager.handleSelfCommand(UUID_, "login", PASSWORD);
                pumpUntil(() -> manager.getAuthState(UUID_) == AuthState.AUTHENTICATED, 15000);
                assertEquals(cycle, bridge.metaRestores, "auth #" + cycle + " restores metadata again");
                assertEquals(cycle, bridge.playerRestores, "auth #" + cycle + " restores Tab again");
            }
            manager.handleSelfCommand(UUID_, "logout", "");
            final int expectedHides = cycle;
            pumpUntil(() -> manager.getAuthState(UUID_) == AuthState.UNAUTHENTICATED
                    && bridge.lockHides >= expectedHides, 10000);
            assertEquals(expectedHides, bridge.lockHides,
                    "logout #" + cycle + " actively clears Team/Scoreboard/BossBar + hides Tab");
        }
    }
}
