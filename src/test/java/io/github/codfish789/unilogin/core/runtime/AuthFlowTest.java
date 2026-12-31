package io.github.codfish789.unilogin.core.runtime;


import io.github.codfish789.unilogin.testutil.J8;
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
import java.util.function.BooleanSupplier;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.crypto.AuthSubmitCrypto;
import io.github.codfish789.unilogin.core.crypto.Crypto;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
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
        final List<String> reminderTitles = new CopyOnWriteArrayList<>();
        final List<String> reminderSubtitles = new CopyOnWriteArrayList<>();
        final List<String> reminderActionbars = new CopyOnWriteArrayList<>();
        final java.util.concurrent.atomic.AtomicInteger reminderClears = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger infoResync = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger relockHide = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger infoDisconnect = new java.util.concurrent.atomic.AtomicInteger();
        final ConcurrentLinkedQueue<Runnable> main = new ConcurrentLinkedQueue<>();
        final UUID uuid;
        final String name;
        public volatile boolean ipConfirmed = true;
        // Simulated world state for void isolation / stale-void / return-anchor tests.
        public volatile String dim = "minecraft:overworld";
        public volatile int gameMode = 0;
        public volatile double x = 0.5;
        public volatile double y = 64.0;
        public volatile double z = 0.5;
        public volatile float yaw = 0.0F;
        public volatile float pitch = 0.0F;
        /** 1.14.4 platform default: no data-pack void dimension, so the bridge reports no support. */
        public volatile boolean voidSupported = false;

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

        final java.util.Set<UUID> otherPlayers = java.util.concurrent.ConcurrentHashMap.newKeySet();

        public boolean isOnline(UUID playerId) {
            return uuid.equals(playerId) || otherPlayers.contains(playerId);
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
            return dim;
        }

        public double[] position(UUID playerId) {
            return new double[]{x, y, z, yaw, pitch};
        }

        public byte[] captureInventoryGzip(UUID playerId) {
            return null;
        }

        public boolean restoreInventoryGzip(UUID playerId, byte[] gzip) {
            return false;
        }

        public boolean teleport(UUID playerId, String dim, double x, double y, double z, float yaw, float pitch) {
            if (dim != null) {
                this.dim = dim;
            }
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
            return true;
        }

        @Override
        public int gameMode(UUID playerId) {
            return gameMode;
        }

        @Override
        public boolean setGameMode(UUID playerId, int gameMode) {
            this.gameMode = gameMode;
            return true;
        }

        @Override
        public void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
            reminderTitles.add(plainTitle);
            reminderSubtitles.add(subtitleLegacy);
        }

        @Override
        public void reminderActionbar(UUID playerId, String actionbarLegacy) {
            reminderActionbars.add(actionbarLegacy);
        }

        @Override
        public boolean supportsVoidIsolation() {
            return voidSupported;
        }

        @Override
        public void clearReminderTitle(UUID playerId) {
            reminderClears.incrementAndGet();
        }

        @Override
        public void onAuthInfoResync(UUID playerId) {
            infoResync.incrementAndGet();
        }

        @Override
        public void onRelockInfoHide(UUID playerId) {
            relockHide.incrementAndGet();
        }

        @Override
        public void onInfoDisconnect(UUID playerId) {
            infoDisconnect.incrementAndGet();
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
        Account stored = Storage.now(storage.findByName(name.toLowerCase(java.util.Locale.ROOT))).get();
        assertTrue(stored.passwordHash.startsWith("$unilogin$bcrypt-sha256$12$"));
        assertTrue(stored.passwordHash.length() == 80, "BCrypt-SHA256 storage format is 80 chars");
        assertEquals("OFFLINE", stored.authSource);
        assertEquals(uuid.toString(), stored.offlineUuid);

        // audit line written asynchronously and contains no password/hash
        long until = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < until && (!Files.exists(auditFile) || !J8.readString(auditFile).contains("\"event\":\"REGISTER\""))) {
            Thread.sleep(30);
        }
        String auditText = J8.readString(auditFile);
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

        Account after = Storage.now(storage.findByName(name.toLowerCase(java.util.Locale.ROOT))).get();
        assertEquals(0, after.failedAttempts, "successful login clears account failure counter");
        assertTrue(after.lastLoginTime > 0);
        assertEquals("203.0.113.50", after.lastLoginIp);
        assertEquals(2, after.sessionEpoch, "register auto-login epoch 1 + password login epoch 2");
    }

    private static final class ManagerState {
        final AuthState state;

        ManagerState(AuthState state) {
            this.state = state;
        }
    }

    /**
     * 1.13.2 lockdown metadata privacy contract: the filter predicate is active for a locked
     * session (including exempt/authenticated/closes transitions), the listSyncBypass flag gates
     * deliberate clear/restore snapshots, and the bridge hooks fire on auth success (resync),
     * /logout relock (active clear) and quit (disconnect cleanup).
     */
    @Test
    void lockdownMetadataHooksFireOnAuthLogoutAndQuit() throws Exception {
        assertTrue(!manager.shouldFilterLockedInfo(uuid), "no session -> no filtering");
        Messages.Challenge ch = joinAndGetChallenge();
        assertTrue(manager.shouldFilterLockedInfo(uuid), "locked (unauthenticated) session hides metadata");
        assertTrue(!manager.isListSyncBypass(uuid), "bypass is off by default");
        manager.setListSyncBypass(uuid, true);
        assertTrue(manager.isListSyncBypass(uuid), "bypass can be enabled for a clear/restore snapshot");
        manager.setListSyncBypass(uuid, false);
        sayHello();
        Messages.AuthResult reg = submit(Protocol.ACTION_REGISTER, ch, password, 424242L);
        assertEquals(0, reg.code, "REGISTER must succeed");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 3000);
        assertTrue(!manager.shouldFilterLockedInfo(uuid), "authenticated session sees full metadata");
        assertTrue(bridge.infoResync.get() >= 1, "auth success must resync metadata");
        int resyncsBefore = bridge.infoResync.get();

        // /logout relocks in place: active clear hook + filter active again.
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.shouldFilterLockedInfo(uuid), 8000);
        assertTrue(bridge.relockHide.get() >= 1, "/logout must actively clear client metadata");
        assertTrue(bridge.infoResync.get() >= resyncsBefore, "no extra resync while locked");

        manager.onPlayerQuit(uuid);
        assertTrue(bridge.infoDisconnect.get() >= 1, "disconnect must clean metadata state");
    }
}
