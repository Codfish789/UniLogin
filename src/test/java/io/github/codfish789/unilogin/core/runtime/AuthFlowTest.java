package io.github.codfish789.unilogin.core.runtime;


import io.github.codfish789.unilogin.testutil.J8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
import io.github.codfish789.unilogin.core.password.PasswordHasher;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.storage.Account;
import io.github.codfish789.unilogin.core.storage.PendingRestore;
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
        final java.util.concurrent.atomic.AtomicInteger titleClears = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger actionbarClears = new java.util.concurrent.atomic.AtomicInteger();
        final ConcurrentLinkedQueue<Runnable> main = new ConcurrentLinkedQueue<>();
        final UUID uuid;
        final String name;
        public volatile boolean ipConfirmed = true;
        public volatile boolean supportsVoid = true;
        /** Current simulated position {x,y,z,yaw,pitch} (mutable for airborne/knockback tests). */
        public volatile double[] pos = new double[]{0.5, 64.0, 0.5, 0, 0};
        /** Simulated ground-safe anchor Y; NaN = bridge default (raw pos Y, i.e. no ground scan). */
        public volatile double safeAnchorY = Double.NaN;
        final List<String> teleports = new CopyOnWriteArrayList<>();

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

        final java.util.Set<UUID> additionalOnline = java.util.concurrent.ConcurrentHashMap.newKeySet();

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

        String dimension = "minecraft:overworld";
        boolean safeLanding = true;
        int gameMode;
        int rescueAttempts;

        public String dimension(UUID playerId) {
            return dimension;
        }

        public int gameMode(UUID playerId) {
            return gameMode;
        }

        public boolean setGameMode(UUID playerId, int mode) {
            gameMode = mode;
            return true;
        }

        public boolean teleportToSafeSpawn(UUID playerId) {
            rescueAttempts++;
            if (safeLanding) {
                dimension = "minecraft:overworld";
            }
            return safeLanding;
        }

        public double[] position(UUID playerId) {
            return pos.clone();
        }

        @Override
        public double safeLockAnchorY(UUID playerId, double x, double y, double z) {
            return Double.isNaN(safeAnchorY) ? y : safeAnchorY;
        }

        public byte[] captureInventoryGzip(UUID playerId) {
            return null;
        }

        public boolean restoreInventoryGzip(UUID playerId, byte[] gzip) {
            return false;
        }

        public boolean teleport(UUID playerId, String dim, double x, double y, double z, float yaw, float pitch) {
            teleports.add(String.valueOf(dim));
            return true;
        }

        @Override
        public boolean supportsVoidIsolation() {
            return supportsVoid;
        }

        @Override
        public void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
            reminderTitles.add(plainTitle + "|" + subtitleLegacy);
        }

        @Override
        public void reminderSubtitle(UUID playerId, String subtitleLegacy) {
            reminderSubtitles.add(subtitleLegacy);
        }

        @Override
        public void reminderActionbar(UUID playerId, String legacyText) {
            reminderActionbars.add(legacyText);
        }

        @Override
        public void clearReminderTitle(UUID playerId) {
            titleClears.incrementAndGet();
        }

        @Override
        public void clearReminderActionbar(UUID playerId) {
            actionbarClears.incrementAndGet();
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

    @Test
    void strandedPlayerIsRescuedBeforeChallenge() throws Exception {
        bridge.dimension = "unilogin:void";
        bridge.gameMode = 3;
        joinAndGetChallenge();
        assertEquals(1, bridge.rescueAttempts);
        assertEquals("minecraft:overworld", bridge.dimension);
        assertEquals(0, bridge.gameMode);
        assertTrue(bridge.disconnects.isEmpty());
    }

    @Test
    void strandedPlayerCannotEnterWithoutSafeGround() {
        bridge.dimension = "unilogin:void";
        bridge.gameMode = 3;
        bridge.safeLanding = false;
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        assertEquals(1, bridge.rescueAttempts);
        assertEquals(1, bridge.disconnects.size());
        assertTrue(bridge.sent.isEmpty());
        assertEquals(3, bridge.gameMode);
    }

    @Test
    void invalidVoidSnapshotIsRetainedInsteadOfBeingRescued() throws Exception {
        PendingRestore invalid = new PendingRestore(uuid.toString(), null, "unilogin:void",
                1, 2, 3, 0, 0, null, null, null, 1700000000000L, 1700000000000L);
        Storage.now(storage.upsertPendingRestore(invalid));
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !bridge.disconnects.isEmpty(), 8000);
        assertEquals(0, bridge.rescueAttempts);
        assertTrue(bridge.teleports.isEmpty());
        assertTrue(last(Protocol.S2C_AUTH_CHALLENGE, 0) == null);
        assertTrue(invalid.sameSnapshot(Storage.now(storage.findPendingRestore(uuid.toString())).get()));
    }

    private void sayHello() throws Exception {
        int from = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> last(Protocol.S2C_MODE_STATE, from) != null, 3000);
    }

    private Messages.AuthResult submit(int action, Messages.Challenge ch, String pw, long rid) throws Exception {
        return submitAs(name, action, ch, pw, rid);
    }

    private Messages.AuthResult submitAs(String username, int action, Messages.Challenge ch, String pw, long rid)
            throws Exception {
        int from = bridge.sent.size();
        AuthSubmitCrypto.BuiltSubmit built = AuthSubmitCrypto.buildSubmit(
                Crypto.parseRsaPublicKeySpki(ch.rsaPublicKeyDer), ch.nonce, rid, action, username,
                pw.getBytes(StandardCharsets.UTF_8));
        manager.handleClientFrame(uuid, Protocol.C2S_AUTH_SUBMIT, built.appFrame);
        pumpUntil(() -> last(Protocol.S2C_AUTH_RESULT, from) != null, 20000);
        Messages.AuthResult ar = ProtocolCodec.parseAuthResult(last(Protocol.S2C_AUTH_RESULT, from).frame);
        assertEquals(rid, ar.requestId);
        return ar;
    }

    private Messages.Kick lastKick(int fromIndex) throws Exception {
        Sent s = last(Protocol.S2C_KICK, fromIndex);
        return s == null ? null : ProtocolCodec.parseKick(s.frame);
    }

    private int countKicks(int fromIndex) {
        int n = 0;
        for (int i = fromIndex; i < bridge.sent.size(); i++) {
            if (bridge.sent.get(i).type == Protocol.S2C_KICK) {
                n++;
            }
        }
        return n;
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

    // ------------------------------------------------------------------ hardening §1
    // Registration failures consume the same shared per-connection attempt budget as login.

    @Test
    void threeFailedRegisterAttemptsKickViaProtocol() throws Exception {
        SecureRandom rnd = new SecureRandom();
        Messages.Challenge ch = joinAndGetChallenge();
        sayHello();
        for (int i = 1; i <= 3; i++) {
            int sentBefore = bridge.sent.size();
            Messages.AuthResult ar = submitAs(name, Protocol.ACTION_REGISTER, ch, "123",
                    (rnd.nextLong() & Long.MAX_VALUE) | 1L);
            assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, ar.code, "register policy failure #" + i);
            assertEquals(3 - i, ar.remainingAttempts, "register failure #" + i + " decrements shared attempts");
            if (i < 3) {
                assertTrue(countKicks(sentBefore) == 0, "no KICK before the third failed registration");
                assertTrue(bridge.disconnects.isEmpty(), "no disconnect before the third failed registration");
                assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
                ch = awaitRotated(sentBefore);
                Thread.sleep(820);
            } else {
                pumpUntil(() -> countKicks(sentBefore) > 0 && !bridge.disconnects.isEmpty(), 5000);
                Messages.Kick kick = lastKick(sentBefore);
                assertNotNull(kick, "third failed registration must emit KICK");
                assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS, kick.reason);
                assertEquals(1, bridge.disconnects.size(), "exactly one disconnect on third failed registration");
                assertTrue(I18n.stripFormatting(bridge.disconnects.get(0)).contains("Too many"));
                assertFalse(manager.isAuthenticated(uuid));
                assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
            }
        }
    }

    @Test
    void twoFailedRegistersThenValidRegisterSucceedsViaProtocol() throws Exception {
        SecureRandom rnd = new SecureRandom();
        Messages.Challenge ch = joinAndGetChallenge();
        sayHello();
        for (int i = 1; i <= 2; i++) {
            int sentBefore = bridge.sent.size();
            Messages.AuthResult ar = submitAs(name, Protocol.ACTION_REGISTER, ch, "123",
                    (rnd.nextLong() & Long.MAX_VALUE) | 1L);
            assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, ar.code);
            assertEquals(3 - i, ar.remainingAttempts);
            ch = awaitRotated(sentBefore);
            Thread.sleep(820);
        }
        Messages.AuthResult ok = submitAs(name, Protocol.ACTION_REGISTER, ch, password,
                (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(0, ok.code, "valid register after two policy failures must succeed");
        assertEquals(0xFF, ok.remainingAttempts);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 3000);
        assertTrue(bridge.disconnects.isEmpty());
        assertTrue(countKicks(0) == 0);
    }

    @Test
    void mixedWrongLoginAndTwoFailedRegistersKickViaProtocol() throws Exception {
        SecureRandom rnd = new SecureRandom();
        Messages.Challenge ch = joinAndGetChallenge();
        sayHello();
        int beforeReg = bridge.sent.size();
        Messages.AuthResult reg = submitAs(name, Protocol.ACTION_REGISTER, ch, password,
                (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(0, reg.code);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 3000);

        int logoutFrom = bridge.sent.size();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && last(Protocol.S2C_AUTH_CHALLENGE, logoutFrom) != null, 10000);
        Messages.Challenge relocked = ProtocolCodec.parseChallenge(last(Protocol.S2C_AUTH_CHALLENGE, logoutFrom).frame);
        Thread.sleep(820);

        int sentBefore = bridge.sent.size();
        Messages.AuthResult wrong = submitAs(name, Protocol.ACTION_LOGIN, relocked, "WrongPass!2345",
                (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(ResultCode.ERR_INVALID_PASSWORD, wrong.code);
        assertEquals(2, wrong.remainingAttempts, "wrong login leaves 2 shared attempts");
        ch = awaitRotated(sentBefore);
        Thread.sleep(820);

        sentBefore = bridge.sent.size();
        Messages.AuthResult fail1 = submitAs(name, Protocol.ACTION_REGISTER, ch, "123",
                (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(ResultCode.ERR_ALREADY_REGISTERED, fail1.code,
                "registering an existing account is a counted register failure");
        assertEquals(1, fail1.remainingAttempts);
        assertTrue(countKicks(sentBefore) == 0 && bridge.disconnects.isEmpty());
        ch = awaitRotated(sentBefore);
        Thread.sleep(820);

        sentBefore = bridge.sent.size();
        Messages.AuthResult fail2 = submitAs(name, Protocol.ACTION_REGISTER, ch, "123",
                (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(ResultCode.ERR_ALREADY_REGISTERED, fail2.code);
        assertEquals(0, fail2.remainingAttempts, "1 login failure + 2 register failures exhausts the budget");
        final int kickBase = sentBefore;
        pumpUntil(() -> countKicks(kickBase) > 0 && !bridge.disconnects.isEmpty(), 5000);
        assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS, lastKick(sentBefore).reason);
        assertEquals(1, bridge.disconnects.size());
    }

    @Test
    void rateLimitedRegisterDoesNotConsumeAttemptBudget() throws Exception {
        SecureRandom rnd = new SecureRandom();
        Messages.Challenge ch = joinAndGetChallenge();
        sayHello();
        int sentBefore = bridge.sent.size();
        Messages.AuthResult first = submitAs(name, Protocol.ACTION_REGISTER, ch, "123",
                (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(ResultCode.ERR_PASSWORD_TOO_SHORT, first.code);
        assertEquals(2, first.remainingAttempts);
        ch = awaitRotated(sentBefore);
        // Immediate second submit is inside minSubmitIntervalMs (750): non-counted ERR_RATE_LIMITED.
        Messages.AuthResult limited = submitAs(name, Protocol.ACTION_REGISTER, ch, "123",
                (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(ResultCode.ERR_RATE_LIMITED, limited.code, "second immediate submit must be rate-limited");
        assertEquals(2, limited.remainingAttempts, "rate-limit is not a counted register failure");
        assertTrue(countKicks(0) == 0 && bridge.disconnects.isEmpty());
        Thread.sleep(820);
        // The rate-limited request never consumed the nonce, so the same rotated challenge is valid.
        Messages.AuthResult ok = submitAs(name, Protocol.ACTION_REGISTER, ch, password,
                (rnd.nextLong() & Long.MAX_VALUE) | 1L);
        assertEquals(0, ok.code, "valid register after rate-limit must succeed");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 3000);
    }

    @Test
    void usernameMismatchRegisterAttemptsCountAndKick() throws Exception {
        SecureRandom rnd = new SecureRandom();
        Messages.Challenge ch = joinAndGetChallenge();
        sayHello();
        for (int i = 1; i <= 3; i++) {
            int sentBefore = bridge.sent.size();
            Messages.AuthResult ar = submitAs("SomeoneElse", Protocol.ACTION_REGISTER, ch, password,
                    (rnd.nextLong() & Long.MAX_VALUE) | 1L);
            assertEquals(ResultCode.ERR_USERNAME_MISMATCH, ar.code, "username mismatch #" + i);
            assertEquals(3 - i, ar.remainingAttempts, "username mismatch counts as register failure #" + i);
            if (i < 3) {
                ch = awaitRotated(sentBefore);
                Thread.sleep(820);
            } else {
                pumpUntil(() -> countKicks(sentBefore) > 0 && !bridge.disconnects.isEmpty(), 5000);
                assertEquals(ResultCode.ERR_TOO_MANY_ATTEMPTS, lastKick(sentBefore).reason);
                assertEquals(1, bridge.disconnects.size());
            }
        }
    }

    @Test
    void registerFailureClassificationMatchesSpec() {
        int[] counted = {ResultCode.ERR_PASSWORD_TOO_SHORT, ResultCode.ERR_PASSWORD_TOO_LONG,
                ResultCode.ERR_PASSWORD_CHARSET, ResultCode.ERR_PASSWORD_EQUALS_USERNAME,
                ResultCode.ERR_PASSWORD_WEAK, ResultCode.ERR_CONFIRM_MISMATCH,
                ResultCode.ERR_USERNAME_MISMATCH, ResultCode.ERR_ALREADY_REGISTERED,
                ResultCode.ERR_REGISTER_DISABLED, ResultCode.ERR_REGISTER_IP_LIMIT};
        int[] notCounted = {ResultCode.ERR_RATE_LIMITED, ResultCode.ERR_REQUEST_IN_FLIGHT,
                ResultCode.ERR_SERVER_BUSY, ResultCode.ERR_PREAUTH_DENIED, ResultCode.ERR_IDENTITY_CONFLICT,
                ResultCode.ERR_STORAGE_UNAVAILABLE, ResultCode.ERR_INTERNAL, ResultCode.ERR_TOO_MANY_ATTEMPTS,
                ResultCode.ERR_IDLE_TIMEOUT, ResultCode.ERR_PROTOCOL_VERSION, ResultCode.ERR_PROTOCOL_VIOLATION,
                ResultCode.ERR_BAD_REQUEST, ResultCode.ERR_UNSUPPORTED_ACTION, ResultCode.ERR_UNSUPPORTED_MESSAGE,
                ResultCode.ERR_INVALID_STATE, ResultCode.ERR_NOT_REGISTERED, ResultCode.ERR_ALREADY_AUTHENTICATED,
                ResultCode.ERR_NONCE_INVALID, ResultCode.ERR_DECRYPT_FAILED};
        for (int c : counted) {
            assertTrue(AuthManager.registerFailureCounts(c), "counted register failure code " + c);
        }
        for (int c : notCounted) {
            assertFalse(AuthManager.registerFailureCounts(c), "non-counted code " + c);
        }
    }

    // ------------------------------------------------------------------ hardening §2.1 / §4

    @Test
    void sqliteDdlIsCanonicalTwelveSingleLineStatements() throws Exception {
        String ddl = new String(Files.readAllBytes(
                Paths.get("src/main/resources/assets/unilogin/ddl/sqlite.sql")), StandardCharsets.UTF_8);
        assertEquals(3127, ddl.getBytes(StandardCharsets.UTF_8).length, "canonical SQLite DDL is 3127 bytes");
        String[] lines = ddl.split("\n", -1);
        assertEquals(13, lines.length, "12 statements + one trailing newline");
        for (int i = 0; i < 12; i++) {
            assertTrue(lines[i].startsWith("CREATE "), "line " + (i + 1) + " must start with CREATE");
            assertTrue(lines[i].endsWith(";"), "line " + (i + 1) + " must end with ;");
        }
        assertTrue(lines[12].isEmpty(), "single trailing newline only");
        assertEquals(4, countOccurrences(ddl, "CREATE TABLE "), "4 canonical tables");
        assertEquals(8, countOccurrences(ddl, "INDEX "), "8 canonical indexes");
        assertFalse(ddl.contains("```"), "stray markdown fence removed");
        assertTrue(ddl.contains("CREATE TABLE IF NOT EXISTS unilogin_meta ( meta_key VARCHAR(64) NOT NULL, "
                        + "meta_value VARCHAR(255) NOT NULL, updated_at BIGINT NOT NULL, PRIMARY KEY (meta_key) );"),
                "canonical single-line inline-PK meta statement");
    }

    private static int countOccurrences(String text, String needle) {
        int n = 0;
        int i = 0;
        while ((i = text.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    private static final class ManagerState {
        final AuthState state;

        ManagerState(AuthState state) {
            this.state = state;
        }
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
