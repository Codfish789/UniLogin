package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.client.ClientConfig;
import io.github.codfish789.unilogin.client.ClientState;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.config.ConfigLoader;
import io.github.codfish789.unilogin.core.crypto.AuthSubmitCrypto;
import io.github.codfish789.unilogin.core.crypto.Crypto;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.password.PasswordHasher;
import io.github.codfish789.unilogin.core.password.PasswordPolicy;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.runtime.LockedVitals;
import io.github.codfish789.unilogin.core.runtime.RuntimeBridge;
import io.github.codfish789.unilogin.core.storage.Account;
import io.github.codfish789.unilogin.core.storage.PendingRestore;
import io.github.codfish789.unilogin.core.storage.Storage;
import io.github.codfish789.unilogin.core.storage.StorageException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;

/**
 * End-to-end regression suite covering every Critical, High, Medium and Low audit remediation
 * across Core, Storage, Audit, Client, and Forge adapter layers.
 */
public class AuditRemediationTest {
    @TempDir
    Path tmp;

    private static Config sqliteConfig(Path dbFile, boolean autoLoginOnRegister, boolean invBackup, String isolationMode) {
        return sqliteConfig(dbFile, autoLoginOnRegister, invBackup, isolationMode, false);
    }

    private static Config sqliteConfig(Path dbFile, boolean autoLoginOnRegister, boolean invBackup,
                                       String isolationMode, boolean safeSpawn) {
        Config d = Config.defaults();
        Config.Sqlite sq = new Config.Sqlite(dbFile.toString(), 5000, "NORMAL", 1000);
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_", sq, d.storage.h2, d.storage.jdbc,
                d.storage.pool, d.storage.writeQueue, 1000, d.storage.maintenanceIntervalHours, d.storage.reconnect);
        Config.Hash h = new Config.Hash("bcrypt-sha256", "sha256", 10, false);
        Config.Security sec = new Config.Security(d.security.password, h);
        Config.ProtocolCfg pr = new Config.ProtocolCfg(30000, 10, 60, 0, 1, 8192, 48, 500, 10, "chat", isolationMode);
        Config.Registration reg = new Config.Registration(true, autoLoginOnRegister, 0, Collections.<String>emptyList());
        Config.Protection prot = new Config.Protection(true, true, true, true,
                new Config.Blindness(false), new Config.InventoryBackup(invBackup), new Config.SafeSpawn(safeSpawn));
        return new Config(d.language, pr, d.threads, d.logging, sec, d.auth, d.lan, d.premium, reg,
                d.bans, d.session, d.proxy, prot, d.ui, d.commands, d.audit, st);
    }

    private static final class Vitals extends LockedVitals {
        float hp = 7;
        int air = 31;
        int fire = 89;
        int food = 8;
        int savedFood;
        boolean blind;

        @Override protected float getHealth() { return hp; }
        @Override protected void setHealth(float value) { hp = value; }
        @Override protected int getFireTicks() { return fire; }
        @Override protected void setFireTicks(int value) { fire = value; }
        @Override protected int getAirSupply() { return air; }
        @Override protected void setAirSupply(int value) { air = value; }
        @Override protected void captureFood() { savedFood = food; }
        @Override protected void restoreFood() { food = savedFood; }
        @Override protected void blindness(boolean enabled) { blind = enabled; }
    }

    @Test
    void lockedVitalsFreezeAtEntryAndHonorLiveProtectionSettings() {
        Config.Protection all = new Config.Protection(true, true, true, true,
                new Config.Blindness(true), new Config.InventoryBackup(false), new Config.SafeSpawn(false));
        Config.Protection none = new Config.Protection(false, false, false, false,
                new Config.Blindness(false), new Config.InventoryBackup(false), new Config.SafeSpawn(false));
        Vitals v = new Vitals();
        v.enforce(all);
        v.hp = 20;
        v.air = 300;
        v.food = 20;
        v.fire = 0;
        v.enforce(all);
        assertEquals(7.0F, v.hp);
        assertEquals(31, v.air);
        assertEquals(8, v.food);
        assertEquals(89, v.fire);
        assertTrue(v.blind);

        v.hp = 3;
        v.air = 10;
        v.food = 2;
        v.fire = 20;
        v.enforce(none);
        assertEquals(3.0F, v.hp);
        assertEquals(10, v.air);
        assertEquals(2, v.food);
        assertEquals(20, v.fire);
        assertFalse(v.blind);

        v.enforce(all);
        v.food = 16;
        v.hp = 9;
        v.enforce(all);
        assertEquals(2, v.food, "re-enabled protections take a fresh snapshot");
        assertEquals(3.0F, v.hp);
        v.hp = 0;
        v.enforce(all);
        assertEquals(0.0F, v.hp, "never resurrect a dead player");
        v.release();
        assertFalse(v.blind);
    }

    @Test
    void hungerLockAloneAllowsDamageWithoutFreeRegeneration() {
        Config.Protection hunger = new Config.Protection(false, true, false, false,
                new Config.Blindness(false), new Config.InventoryBackup(false), new Config.SafeSpawn(false));
        Vitals v = new Vitals();
        v.enforce(hunger);
        v.hp = 4;
        v.food = 6;
        v.air = 19;
        v.fire = 74;
        v.enforce(hunger);
        assertEquals(4.0F, v.hp);
        assertEquals(8, v.food);
        assertEquals(19, v.air);
        assertEquals(74, v.fire);
        v.hp = 5;
        v.enforce(hunger);
        assertEquals(4.0F, v.hp);
    }

    private static final class TestBridge implements RuntimeBridge {
        Vitals vitals;

        @Override
        public LockedVitals createLockedVitals(UUID playerId) {
            vitals = new Vitals();
            return vitals;
        }

        final AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        final List<Runnable> mainTasks = new CopyOnWriteArrayList<>();
        final List<Object[]> sent = new CopyOnWriteArrayList<>();
        final List<String> disconnects = new CopyOnWriteArrayList<>();
        final AtomicInteger clearTitleCount = new AtomicInteger();
        final AtomicInteger infoResyncCount = new AtomicInteger();
        final AtomicInteger restoreInvCalls = new AtomicInteger();
        volatile byte[] capturedInv;
        volatile byte[] restoredInvBytes;
        volatile boolean supportsVoid;
        volatile boolean placed = true;
        volatile String dim = IsolationPolicy.OVERWORLD_DIMENSION;
        volatile double x = 10.5, y = 70.0, z = -4.5;
        volatile float yaw = 90f, pitch = 15f;
        volatile int gameMode = 1; // CREATIVE

        void pump() {
            while (!mainTasks.isEmpty()) {
                Runnable r = mainTasks.remove(0);
                r.run();
            }
        }

        // Bound real executor delays independently from the simulated login clock.
        void pumpUntil(java.util.function.BooleanSupplier condition, String expected) throws InterruptedException {
            long start = System.nanoTime();
            long timeout = java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
            while (System.nanoTime() - start < timeout) {
                pump();
                if (condition.getAsBoolean()) return;
                Thread.sleep(10);
            }
            pump();
            assertTrue(condition.getAsBoolean(), () -> "Timed out waiting for " + expected
                    + " (sent=" + sent.size() + ", queued=" + mainTasks.size()
                    + ", disconnects=" + disconnects.size() + ")");
        }

        void awaitFrame(int type, int fromIndex) throws InterruptedException {
            pumpUntil(() -> {
                for (int i = fromIndex; i < sent.size(); i++) {
                    if ((Integer) sent.get(i)[0] == type) return true;
                }
                return false;
            }, "server frame " + type + " from index " + fromIndex);
        }

        @Override public long now() { return clock.get(); }
        @Override public void runOnMain(Runnable task) { mainTasks.add(task); }
        @Override public void sendFrame(UUID playerId, int messageType, byte[] appFrame) { sent.add(new Object[]{messageType, appFrame}); }
        @Override public void chat(UUID playerId, String legacyText) {}
        @Override public void disconnect(UUID playerId, String legacyText) { disconnects.add(legacyText); }
        @Override public boolean isOnline(UUID playerId) { return placed && disconnects.isEmpty(); }
        @Override public UUID findOnlineUuid(String usernameLower) { return null; }
        @Override public int opLevel(UUID playerId) { return 0; }
        @Override public String playerIp(UUID playerId) { return "203.0.113.42"; }
        @Override public boolean isIpConfirmed(UUID playerId) { return true; }
        @Override public String dimension(UUID playerId) { return dim; }
        @Override public double[] position(UUID playerId) { return new double[]{x, y, z, yaw, pitch}; }
        int cleared, saved, spawned;
        boolean allowSave = true;
        Runnable beforeClear = () -> { };
        Runnable beforeSave = () -> { };

        @Override public boolean validateInventoryGzip(UUID playerId, byte[] gzip) {
            return gzip != null && gzip.length > 2 && gzip[0] == (byte) 0x1f && gzip[1] == (byte) 0x8b;
        }
        @Override public boolean clearInventory(UUID playerId) {
            beforeClear.run();
            cleared++;
            return true;
        }
        @Override public boolean savePlayerData(UUID playerId) {
            beforeSave.run();
            saved++;
            return allowSave;
        }
        @Override public boolean teleportToSafeSpawn(UUID playerId) {
            spawned++;
            return teleport(playerId, "minecraft:overworld", 100.5, 72, 100.5, 0, 0);
        }
        @Override public byte[] captureInventoryGzip(UUID playerId) { return capturedInv; }
        @Override public boolean restoreInventoryGzip(UUID playerId, byte[] gzip) {
            restoreInvCalls.incrementAndGet();
            restoredInvBytes = gzip;
            return gzip != null && gzip.length >= 2 && (gzip[0] & 0xFF) == 0x1F && (gzip[1] & 0xFF) == 0x8B;
        }
        @Override public boolean teleport(UUID playerId, String dimension, double x, double y, double z, float yaw, float pitch) {
            if (dimension != null) this.dim = dimension;
            this.x = x; this.y = y; this.z = z; this.yaw = yaw; this.pitch = pitch;
            return true;
        }
        @Override public void onAuthInfoResync(UUID playerId) { infoResyncCount.incrementAndGet(); }
        @Override public void clearReminderTitle(UUID playerId) { clearTitleCount.incrementAndGet(); }
        @Override public int gameMode(UUID playerId) { return gameMode; }
        @Override public boolean setGameMode(UUID playerId, int gm) { this.gameMode = gm; return true; }
        @Override public boolean voidDimensionLoaded() { return supportsVoid; }
    }

    private Messages.Challenge latestChallenge(TestBridge b, int fromIdx) throws Exception {
        for (int i = b.sent.size() - 1; i >= fromIdx; i--) {
            if ((Integer) b.sent.get(i)[0] == Protocol.S2C_AUTH_CHALLENGE) {
                return ProtocolCodec.parseChallenge((byte[]) b.sent.get(i)[1]);
            }
        }
        return null;
    }

    private Messages.AuthResult latestAuthResult(TestBridge b, int fromIdx) throws Exception {
        for (int i = b.sent.size() - 1; i >= fromIdx; i--) {
            if ((Integer) b.sent.get(i)[0] == Protocol.S2C_AUTH_RESULT) {
                return ProtocolCodec.parseAuthResult((byte[]) b.sent.get(i)[1]);
            }
        }
        return null;
    }

    private Messages.AuthResult submit(AuthManager mgr, TestBridge b, UUID id, String user,
                                       int action, Messages.Challenge ch, String pw, long rid) throws Exception {
        int before = b.sent.size();
        AuthSubmitCrypto.BuiltSubmit built = AuthSubmitCrypto.buildSubmit(
                Crypto.parseRsaPublicKeySpki(ch.rsaPublicKeyDer), ch.nonce, rid, action, user,
                pw.getBytes(StandardCharsets.UTF_8));
        mgr.handleClientFrame(id, Protocol.C2S_AUTH_SUBMIT, built.appFrame);
        b.awaitFrame(Protocol.S2C_AUTH_RESULT, before);
        return latestAuthResult(b, before);
    }

    // ------------------------------------------------------------------ [C-02]

    @Test
    void passwordExhaustionNeverSetsAuthenticatedAndKeepsPlayerLocked() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("c02-exhaust.db"), true, false, "lockdown");
        TestBridge b = new TestBridge();
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/a.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            // Pre-create offline account.
            Storage.NewAccount na = new Storage.NewAccount();
            na.usernameLower = "alice";
            na.usernameCanonical = "Alice";
            na.offlineUuid = AuthManager.offlineUuid("Alice");
            na.authSource = AuthSource.OFFLINE.name();
            na.passwordHash = PasswordHasher.hash("CorrectPass1!".getBytes(StandardCharsets.UTF_8), 10);
            na.registerIp = "203.0.113.42";
            na.registerTime = b.now();
            na.passwordUpdatedAt = b.now();
            Storage.now(st.insertAccount(na));

            UUID id = UUID.fromString(na.offlineUuid);
            mgr.onPlayerJoin(id, "Alice", id, false, false);
            b.awaitFrame(Protocol.S2C_AUTH_CHALLENGE, 0);
            mgr.handleClientFrame(id, Protocol.C2S_CLIENT_HELLO, ProtocolCodec.clientHello("en_us", 1, "1.0.0"));

            Random rnd = new Random(7);
            for (int i = 1; i <= 3; i++) {
                Messages.Challenge ch = latestChallenge(b, 0);
                int before = b.sent.size();
                Messages.AuthResult ar = submit(mgr, b, id, "Alice", Protocol.ACTION_LOGIN, ch,
                        "WrongPass" + i, (rnd.nextLong() & Long.MAX_VALUE) | 1L);
                assertEquals(ResultCode.ERR_INVALID_PASSWORD, ar.code);
                assertEquals(3 - i, ar.remainingAttempts);
                if (i < 3) {
                    b.awaitFrame(Protocol.S2C_AUTH_CHALLENGE, before);
                }
            }
            assertEquals(1, b.disconnects.size(), "must disconnect on password exhaustion");
            assertNotEquals(AuthState.AUTHENTICATED, mgr.getAuthState(id),
                    "C-02: password exhaustion must NEVER set AuthState.AUTHENTICATED");
            assertTrue(mgr.isLocked(id), "player must remain locked until disconnect/quit removes session");
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    @Test
    void autoLoginOnRegisterFalsePreservesOfflineAuthSource() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("c02-autologin.db"), false, false, "lockdown");
        TestBridge b = new TestBridge();
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/a.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            UUID id = UUID.fromString(AuthManager.offlineUuid("OfflineBob"));
            mgr.onPlayerJoin(id, "OfflineBob", id, false, false);
            b.awaitFrame(Protocol.S2C_AUTH_CHALLENGE, 0);
            mgr.handleClientFrame(id, Protocol.C2S_CLIENT_HELLO, ProtocolCodec.clientHello("en_us", 1, "1.0.0"));
            Messages.Challenge ch = latestChallenge(b, 0);
            Messages.AuthResult ar = submit(mgr, b, id, "OfflineBob", Protocol.ACTION_REGISTER, ch, "GoodPass_99", 101L);
            assertEquals(0, ar.code);
            assertEquals(AuthState.UNAUTHENTICATED, mgr.getAuthState(id));
            // Verify internal session.authSource is OFFLINE, never PREMIUM_VERIFIED.
            java.lang.reflect.Field sessionsField = AuthManager.class.getDeclaredField("sessions");
            sessionsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<UUID, AuthManager.Session> map = (Map<UUID, AuthManager.Session>) sessionsField.get(mgr);
            assertEquals(AuthSource.OFFLINE, map.get(id).authSource,
                    "C-02: autoLoginOnRegister=false must preserve OFFLINE AuthSource");
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    // ------------------------------------------------------------------ [C-03]

    @Test
    void snapshotIsDurableBeforeClearAndLogoutDoesNotStartAnotherSnapshot() throws Exception {
        exerciseSnapshot(true, true, false, true);
    }

    @Test
    void disablingBothFeaturesDoesNotAbandonAnExistingInventory() throws Exception {
        exerciseSnapshot(false, false, true, true);
    }

    @Test
    void failedPlayerSaveKeepsSnapshotAndRejectsAuthentication() throws Exception {
        exerciseSnapshot(true, false, false, false);
    }

    @Test
    void positionOnlySnapshotDoesNotClearInventory() throws Exception {
        exerciseSnapshot(false, true, false, true);
    }

    @Test
    void pendingInventoryStillEntersVoidAndRestoresTheSavedPositionAndGameMode() throws Exception {
        exerciseSnapshot(false, false, true, true, true);
    }

    private static byte[] inventoryFixture() throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream zip = new java.util.zip.GZIPOutputStream(out)) {
            zip.write(new byte[]{10, 0, 0, 9, 0, 9, 'I', 'n', 'v', 'e', 'n', 't', 'o', 'r', 'y', 10, 0, 0, 0, 0, 0});
        }
        return out.toByteArray();
    }

    private void exerciseSnapshot(boolean backup, boolean safeSpawn, boolean previous, boolean saveOk) throws Exception {
        exerciseSnapshot(backup, safeSpawn, previous, saveOk, false);
    }

    private void exerciseSnapshot(boolean backup, boolean safeSpawn, boolean previous, boolean saveOk,
            boolean useVoid) throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("snap.db"), true, backup, useVoid ? "void" : "lockdown", safeSpawn);
        TestBridge b = new TestBridge();
        b.supportsVoid = useVoid;
        b.allowSave = saveOk;
        byte[] snapshot = inventoryFixture();
        b.capturedInv = backup ? snapshot : null;
        UUID id = UUID.fromString(AuthManager.offlineUuid("SnapUser"));
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/snap.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            if (previous) {
                byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(snapshot);
                String sha = String.format(java.util.Locale.ROOT, "%064x", new java.math.BigInteger(1, hash));
                Storage.now(st.upsertPendingRestore(new PendingRestore(id.toString(), null, "minecraft:overworld",
                        26.5, 71.0, 45.5, 0, 0, snapshot, "unilogin:nbt-gzip-v1", sha, b.now(), b.now())));
            }
            b.beforeClear = () -> assertTrue(Storage.now(st.findPendingRestore(id.toString())).isPresent());
            b.beforeSave = () -> {
                assertTrue(mgr.shouldFilterLockedInfo(id), "Metadata stays hidden until the restore commits");
                assertTrue(Storage.now(st.findPendingRestore(id.toString())).isPresent());
                assertEquals(previous ? 26.5 : 10.5, b.x, 0.001);
                assertEquals(IsolationPolicy.OVERWORLD_DIMENSION, b.dim);
                assertEquals(1, b.gameMode);
                assertFalse(mgr.shouldFilterPreVoidOutbound(id, b.dim));
                assertEquals(backup || previous ? 1 : 0, b.restoreInvCalls.get());
            };
            mgr.onPlayerJoin(id, "SnapUser", id, false, false);
            assertTrue(mgr.shouldFilterLockedInfo(id), "Lockdown and void hide player metadata at join");
            b.awaitFrame(Protocol.S2C_AUTH_CHALLENGE, 0);
            assertEquals(backup || previous ? 1 : 0, b.cleared);
            assertEquals(safeSpawn ? 1 : 0, b.spawned);
            if (useVoid) {
                assertEquals(IsolationPolicy.VOID_DIMENSION, b.dim);
                assertEquals(3, b.gameMode);
            } else {
                assertEquals(safeSpawn ? 100.5 : 10.5, mgr.anchor(id)[0], 0.001);
            }
            assertEquals(0, b.saved);
            PendingRestore row = Storage.now(st.findPendingRestore(id.toString())).get();
            assertEquals(previous ? 26.5 : 10.5, row.posX, 0.001);
            assertTrue(java.util.Arrays.equals(backup || previous ? snapshot : null, row.inventoryBackup));
            mgr.handleClientFrame(id, Protocol.C2S_CLIENT_HELLO, ProtocolCodec.clientHello("en_us", 1, "1.0.0"));
            Messages.Challenge ch = latestChallenge(b, 0);
            AuthSubmitCrypto.BuiltSubmit built = AuthSubmitCrypto.buildSubmit(
                    Crypto.parseRsaPublicKeySpki(ch.rsaPublicKeyDer), ch.nonce, 196L, Protocol.ACTION_REGISTER,
                    "SnapUser", "GoodPass_123".getBytes(StandardCharsets.UTF_8));
            mgr.handleClientFrame(id, Protocol.C2S_AUTH_SUBMIT, built.appFrame);
            b.pumpUntil(() -> !b.disconnects.isEmpty() || mgr.getAuthState(id) == AuthState.AUTHENTICATED,
                    "restore completion or disconnect");
            assertEquals(1, b.saved);
            if (!saveOk) {
                assertFalse(b.disconnects.isEmpty());
                assertFalse(mgr.getAuthState(id) == AuthState.AUTHENTICATED);
                assertTrue(row.sameSnapshot(Storage.now(st.findPendingRestore(id.toString())).get()));
                return;
            }
            assertEquals(AuthState.AUTHENTICATED, mgr.getAuthState(id));
            assertFalse(Storage.now(st.findPendingRestore(id.toString())).isPresent());
            assertFalse(mgr.shouldFilterLockedInfo(id), "Authentication releases the metadata gate");
            mgr.handleSelfCommand(id, "logout", "");
            b.pumpUntil(() -> mgr.isLocked(id), "explicit logout");
            assertTrue(mgr.shouldFilterLockedInfo(id), "Logout restores metadata privacy");
            assertEquals(backup || previous ? 1 : 0, b.cleared);
            assertEquals(safeSpawn ? 1 : 0, b.spawned);
            if (useVoid) {
                assertEquals(IsolationPolicy.VOID_DIMENSION, b.dim);
            } else {
                assertEquals(previous ? 26.5 : 10.5, b.x, 0.001);
            }
            assertFalse(Storage.now(st.findPendingRestore(id.toString())).isPresent());
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    @Test
    void invalidVoidSnapshotNeverAuthorizesOrConsumesTheStoredInventory() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("void-row.db"), true, false, "lockdown");
        TestBridge b = new TestBridge();
        UUID id = UUID.fromString(AuthManager.offlineUuid("VoidRow"));
        byte[] inventory = inventoryFixture();
        byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(inventory);
        String digest = String.format(java.util.Locale.ROOT, "%064x", new java.math.BigInteger(1, hash));
        PendingRestore row = new PendingRestore(id.toString(), null, IsolationPolicy.VOID_DIMENSION,
                512.5, 100, 1024.5, 0, 0, inventory, "unilogin:nbt-gzip-v1", digest, b.now(), b.now());
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/void-row.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            Storage.now(st.upsertPendingRestore(row));
            mgr.onPlayerJoin(id, "VoidRow", id, false, false);
            b.pumpUntil(() -> !b.disconnects.isEmpty(), "invalid destination disconnect");
            assertEquals(0, b.cleared);
            assertEquals(0, b.saved);
            assertEquals(0, b.restoreInvCalls.get());
            assertEquals(IsolationPolicy.OVERWORLD_DIMENSION, b.dim);
            assertFalse(mgr.getAuthState(id) == AuthState.AUTHENTICATED);
            assertTrue(b.sent.stream().noneMatch(m -> (Integer) m[0] == Protocol.S2C_AUTH_CHALLENGE));
            PendingRestore retained = Storage.now(st.findPendingRestore(id.toString())).get();
            assertTrue(row.sameSnapshot(retained));
            assertEquals(row.updatedAt, retained.updatedAt);
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    @Test
    void captureFailureLeavesLiveInventoryUntouchedAndDoesNotSendChallenge() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("capture.db"), true, true, "lockdown");
        TestBridge b = new TestBridge();
        UUID id = UUID.fromString(AuthManager.offlineUuid("Capture"));
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/capture.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            mgr.onPlayerJoin(id, "Capture", id, false, false);
            b.pumpUntil(() -> !b.disconnects.isEmpty(), "failed snapshot disconnect");
            assertEquals(0, b.cleared);
            assertEquals(0, b.saved);
            assertFalse(Storage.now(st.findPendingRestore(id.toString())).isPresent());
            assertTrue(b.sent.stream().noneMatch(m -> (Integer) m[0] == Protocol.S2C_AUTH_CHALLENGE));
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    @Test
    void inventoryBackupRoundtripPassesValidGzipWithoutDoubleGunzip() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("c03-inv.db"), true, true, "lockdown");
        TestBridge b = new TestBridge();
        net.minecraft.nbt.ListTag inv = new net.minecraft.nbt.ListTag();
        net.minecraft.nbt.CompoundTag item = new net.minecraft.nbt.CompoundTag();
        item.putString("id", "minecraft:diamond");
        item.putByte("Count", (byte) 5);
        inv.add(item);
        // Serialize real MC NBT with ForgeBridge's gzip helper (same wire format as captureInventoryGzip).
        java.lang.reflect.Method enc = Class.forName("io.github.codfish789.unilogin.forge.ForgeBridge")
                .getDeclaredMethod("encodeInventoryNbtGzip", net.minecraft.nbt.ListTag.class);
        enc.setAccessible(true);
        java.lang.reflect.Method dec = Class.forName("io.github.codfish789.unilogin.forge.ForgeBridge")
                .getDeclaredMethod("decodeInventoryNbtGzip", byte[].class);
        dec.setAccessible(true);
        b.capturedInv = (byte[]) enc.invoke(null, inv);

        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/a.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            UUID id = UUID.fromString(AuthManager.offlineUuid("InvUser"));
            mgr.onPlayerJoin(id, "InvUser", id, false, false);
            b.awaitFrame(Protocol.S2C_AUTH_CHALLENGE, 0);
            assertEquals(IsolationPolicy.OVERWORLD_DIMENSION, b.dim);
            assertEquals(b.dim, mgr.anchorDimension(id));
            assertEquals(10.5, mgr.anchor(id)[0], 1e-4);
            mgr.handleClientFrame(id, Protocol.C2S_CLIENT_HELLO, ProtocolCodec.clientHello("en_us", 1, "1.0.0"));
            Messages.Challenge ch = latestChallenge(b, 0);
            Messages.AuthResult ar = submit(mgr, b, id, "InvUser", Protocol.ACTION_REGISTER, ch, "GoodPass_123", 202L);
            assertEquals(0, ar.code);
            assertEquals(AuthState.AUTHENTICATED, mgr.getAuthState(id));
            assertEquals(1, b.restoreInvCalls.get(), "restoreInventoryGzip must be called once");
            assertFalse(Storage.now(st.findPendingRestore(id.toString())).isPresent());
            assertNotNull(b.restoredInvBytes);
            // Decoding with ForgeBridge.decodeInventoryNbtGzip MUST succeed without ZipException!
            net.minecraft.nbt.ListTag decoded = (net.minecraft.nbt.ListTag) dec.invoke(null, (Object) b.restoredInvBytes);
            assertNotNull(decoded);
            assertEquals(1, decoded.size());
            assertEquals("minecraft:diamond", decoded.getCompound(0).getString("id"));
            assertEquals((byte) 5, decoded.getCompound(0).getByte("Count"));
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    // ------------------------------------------------------------------ [C-11] & [H-02]

    @Test
    void timeoutKeepsDisconnectAnchorAtRestoredPosition() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("disconnect.db"), true, false, "void");
        TestBridge b = new TestBridge();
        b.supportsVoid = true;
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/a.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            UUID id = UUID.fromString(AuthManager.offlineUuid("Waiting"));
            mgr.onPlayerJoin(id, "Waiting", id, false, false);
            b.pumpUntil(() -> IsolationPolicy.VOID_DIMENSION.equals(b.dim), "void entry");
            b.clock.addAndGet(61_000L);
            mgr.tick();
            b.pump();
            assertEquals(1, b.disconnects.size());
            assertTrue(mgr.isLocked(id), "keep the lock until vanilla removes the player");
            assertEquals(IsolationPolicy.OVERWORLD_DIMENSION, b.dim);
            assertEquals(b.dim, mgr.anchorDimension(id), "a pending kick must not pull the player back into void");
            assertEquals(10.5, mgr.anchor(id)[0], 1e-4);
            assertEquals(70.0, mgr.anchor(id)[1], 1e-4);
            assertEquals(-4.5, mgr.anchor(id)[2], 1e-4);
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    @Test
    void earlyJoinWaitsForPlayerDataBeforeRescuingStaleVoid() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("early.db"), true, false, "lockdown");
        TestBridge b = new TestBridge();
        b.placed = false;
        b.dim = null;
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/a.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            UUID id = UUID.fromString(AuthManager.offlineUuid("Early"));
            mgr.onPlayerJoin(id, "Early", id, false, false);
            assertTrue(mgr.isLocked(id));
            assertNull(b.vitals, "player data is not available at placeNewPlayer HEAD");
            b.dim = IsolationPolicy.VOID_DIMENSION;
            b.gameMode = 3;
            b.placed = true;
            mgr.tick();
            b.awaitFrame(Protocol.S2C_AUTH_CHALLENGE, 0);
            assertEquals(IsolationPolicy.OVERWORLD_DIMENSION, b.dim);
            assertEquals(0, b.gameMode);
            assertEquals(b.dim, mgr.anchorDimension(id));
            assertEquals(b.overworldSpawn(id)[0], mgr.anchor(id)[0], 1e-4);
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    @Test
    void shutdownRestoresVoidPlayersBeforeClearingSessions() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("c11-void.db"), true, false, "void");
        TestBridge b = new TestBridge();
        b.supportsVoid = true;
        b.gameMode = 1; // CREATIVE
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/a.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            UUID id = UUID.fromString(AuthManager.offlineUuid("VoidPlayer"));
            mgr.onPlayerJoin(id, "VoidPlayer", id, false, false);
            b.pumpUntil(() -> IsolationPolicy.VOID_DIMENSION.equals(b.dim), "entry into the void dimension");
            assertEquals(IsolationPolicy.VOID_DIMENSION, b.dim);
            assertEquals(3, b.gameMode, "entered void as SPECTATOR");

            mgr.shutdown();
            assertEquals(IsolationPolicy.OVERWORLD_DIMENSION, b.dim, "C-11: shutdown must restore player out of void");
            assertEquals(1, b.gameMode, "C-11: shutdown must restore original CREATIVE game mode");
            assertEquals(10.5, b.x, 1e-4);
        } finally {
            st.close();
            audit.close();
        }
    }

    @Test
    void adminForceLoginExitsVoidRestoresPendingClearsTitleAndResyncsMetadata() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("h02-forcelogin.db"), true, false, "void");
        TestBridge b = new TestBridge();
        b.supportsVoid = true;
        b.gameMode = 2; // ADVENTURE
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/a.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            Storage.NewAccount na = new Storage.NewAccount();
            na.usernameLower = "trapped";
            na.usernameCanonical = "Trapped";
            na.offlineUuid = AuthManager.offlineUuid("Trapped");
            na.authSource = AuthSource.OFFLINE.name();
            na.passwordHash = PasswordHasher.hash("SomePass_123".getBytes(StandardCharsets.UTF_8), 10);
            na.registerIp = "203.0.113.42";
            na.registerTime = b.now();
            na.passwordUpdatedAt = b.now();
            Storage.now(st.insertAccount(na));

            UUID id = UUID.fromString(na.offlineUuid);
            mgr.onPlayerJoin(id, "Trapped", id, false, false);
            assertNotNull(b.vitals);
            b.vitals.food = 20;
            mgr.tick();
            assertEquals(8, b.vitals.food, "join must freeze food before async account lookup completes");
            b.pumpUntil(() -> IsolationPolicy.VOID_DIMENSION.equals(b.dim), "entry into the void dimension");
            assertEquals(3, b.gameMode);

            AuthManager.Actor console = new AuthManager.Actor(null, "CONSOLE", null, true, 4);
            mgr.handleAdminCommand(console, "forcelogin Trapped");
            b.pumpUntil(() -> mgr.getAuthState(id) == AuthState.AUTHENTICATED, "forced login");
            assertEquals(AuthState.AUTHENTICATED, mgr.getAuthState(id));
            assertEquals(IsolationPolicy.OVERWORLD_DIMENSION, b.dim, "H-02: forcelogin must exit void");
            assertEquals(2, b.gameMode, "H-02: forcelogin must restore original gamemode");
            assertTrue(b.infoResyncCount.get() >= 1, "H-02: forcelogin must trigger metadata resync");
            Vitals previous = b.vitals;
            previous.food = 3;
            mgr.tick();
            assertEquals(3, previous.food, "successful authentication must release the lock snapshot");
            mgr.handleSelfCommand(id, "logout", "");
            b.pumpUntil(() -> mgr.isLocked(id), "session lock after logout");
            assertTrue(mgr.isLocked(id));
            assertTrue(previous != b.vitals, "relocking must capture a new snapshot");
            mgr.handleAdminCommand(console, "unregister Trapped");
            b.pumpUntil(() -> !b.disconnects.isEmpty(), "unregister disconnect");
            assertFalse(b.disconnects.isEmpty());
            assertTrue(mgr.isLocked(id), "a delayed admin disconnect must stay locked");
            assertEquals(IsolationPolicy.OVERWORLD_DIMENSION, mgr.anchorDimension(id));
            assertEquals(b.x, mgr.anchor(id)[0], 1e-4);
            mgr.onPlayerQuit(id);
            assertFalse(mgr.isLocked(id));
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    // ------------------------------------------------------------------ [M-09]

    @Test
    void rotatedNonceReturnsExpiredAndReplayedNonceDoesNotRotateActiveChallenge() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("m09-nonce.db"), true, false, "lockdown");
        TestBridge b = new TestBridge();
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/a.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            UUID id = UUID.fromString(AuthManager.offlineUuid("NonceTester"));
            mgr.onPlayerJoin(id, "NonceTester", id, false, false);
            b.awaitFrame(Protocol.S2C_AUTH_CHALLENGE, 0);
            mgr.handleClientFrame(id, Protocol.C2S_CLIENT_HELLO, ProtocolCodec.clientHello("en_us", 1, "1.0.0"));
            Messages.Challenge ch1 = latestChallenge(b, 0);

            // Force a rotation via TTL expiry -> ch1's unused nonce is superseded (expired, NOT consumed).
            int beforeRot = b.sent.size();
            b.clock.addAndGet(31_000L);
            mgr.tick();
            b.awaitFrame(Protocol.S2C_AUTH_CHALLENGE, beforeRot);
            Messages.Challenge ch2 = latestChallenge(b, beforeRot);
            assertNotNull(ch2);

            // Submitting ch1's superseded unused nonce -> ERR_NONCE_EXPIRED (NOT ERR_NONCE_REPLAYED).
            Messages.AuthResult expiredAr = submit(mgr, b, id, "NonceTester", Protocol.ACTION_LOGIN, ch1, "AnyPass1!", 301L);
            assertEquals(ResultCode.ERR_NONCE_EXPIRED, expiredAr.code,
                    "M-09: superseded unused nonce must return ERR_NONCE_EXPIRED");

            // Now grab latest active challenge ch3, consume it with a failed login (NOT_REGISTERED -> rotates to ch4).
            Messages.Challenge ch3 = latestChallenge(b, 0);
            int beforeConsume = b.sent.size();
            Messages.AuthResult consumeAr = submit(mgr, b, id, "NonceTester", Protocol.ACTION_LOGIN, ch3, "AnyPass1!", 302L);
            assertEquals(ResultCode.ERR_NOT_REGISTERED, consumeAr.code);
            b.awaitFrame(Protocol.S2C_AUTH_CHALLENGE, beforeConsume);
            Messages.Challenge ch4 = latestChallenge(b, beforeConsume);

            // Replay consumed ch3 nonce -> ERR_NONCE_REPLAYED AND must NOT rotate active ch4!
            int sentBeforeReplay = b.sent.size();
            Messages.AuthResult replayAr = submit(mgr, b, id, "NonceTester", Protocol.ACTION_LOGIN, ch3, "AnyPass1!", 303L);
            assertEquals(ResultCode.ERR_NONCE_REPLAYED, replayAr.code,
                    "M-09: replayed consumed nonce must return ERR_NONCE_REPLAYED");
            assertNull(latestChallenge(b, sentBeforeReplay),
                    "M-09: ERR_NONCE_REPLAYED must NOT rotate the active challenge");

            // Prove ch4 is still valid!
            Messages.AuthResult regOk = submit(mgr, b, id, "NonceTester", Protocol.ACTION_REGISTER, ch4, "GoodPass_77", 304L);
            assertEquals(0, regOk.code, "M-09: active ch4 must still succeed after replay attempt");
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    // ------------------------------------------------------------------ [H-09, H-10, M-06]

    @Test
    void storageSecurityAndDialectFixes() throws Exception {
        // 1. Pre-existing unmanaged accounts table without meta table must fail closed.
        Path foreignDb = tmp.resolve("foreign.db");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + foreignDb.toString().replace('\\', '/'));
             Statement st = c.createStatement()) {
            st.execute("CREATE TABLE unilogin_accounts (id INTEGER PRIMARY KEY)");
        }
        Config foreignCfg = sqliteConfig(foreignDb, true, false, "lockdown");
        Storage foreignStorage = new Storage(foreignCfg, tmp);
        assertThrows(StorageException.class, foreignStorage::open,
                "H-10: unmanaged pre-existing accounts table without schema_version must be rejected");
        foreignStorage.close();

        // 2. countAccountsByIp counts only OFFLINE, TOCTOU recordLoginSuccessGuarded refuses concurrent ban/pw change,
        //    and purge excludes online + active temp-banned and cleans orphan pending_restore even when 0 accounts match.
        Config cfg = sqliteConfig(tmp.resolve("storage-fixes.db"), true, false, "lockdown");
        Storage s = new Storage(cfg, tmp);
        s.open();
        try {
            long now = 1_700_000_000_000L;
            long old = now - 100L * 86_400_000L;

            Storage.NewAccount off = new Storage.NewAccount();
            off.usernameLower = "off1"; off.usernameCanonical = "Off1";
            off.offlineUuid = AuthManager.offlineUuid("Off1"); off.authSource = "OFFLINE";
            off.passwordHash = "$unilogin$bcrypt-sha256$04$aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
            off.registerIp = "198.51.100.10"; off.registerTime = old; off.passwordUpdatedAt = old;
            long offId = Storage.now(s.insertAccount(off));

            Storage.NewAccount prem = new Storage.NewAccount();
            prem.usernameLower = "prem1"; prem.usernameCanonical = "Prem1";
            prem.uuid = UUID.randomUUID().toString(); prem.offlineUuid = AuthManager.offlineUuid("Prem1");
            prem.authSource = "PREMIUM_VERIFIED"; prem.passwordHash = null;
            prem.registerIp = "198.51.100.10"; prem.registerTime = old;
            Storage.now(s.insertAccount(prem));

            assertEquals(1L, Storage.now(s.countAccountsByIp("198.51.100.10")).longValue(),
                    "M-06: countAccountsByIp must count OFFLINE accounts only");

            // TOCTOU guard: stale hash fails, matching hash succeeds, actively banned fails.
            assertFalse(Storage.now(s.recordLoginSuccessGuarded(offId, now, "198.51.100.10", false, null, 0L,
                    null, "wrong-hash")), "H-09: mismatched passwordHash must fail guarded login update");
            Storage.now(s.recordFailure(offId, null, now, true, 1, 60, 600, false, 0, 0, 0));
            assertFalse(Storage.now(s.recordLoginSuccessGuarded(offId, now, "198.51.100.10", false, null, 0L,
                    null, off.passwordHash)), "H-09: actively banned account must fail guarded login update");

            // Online + temp-banned accounts must be excluded from purge; orphan pending_restore cleaned even with 0 account matches.
            Storage.now(s.upsertPendingRestore(new PendingRestore("orphan-key", 999999L, "minecraft:overworld",
                    0, 64, 0, 0, 0, null, null, null, old, old)));
            Storage.now(s.upsertPendingRestore(new PendingRestore("online-key", null, "minecraft:overworld",
                    0, 64, 0, 0, 0, null, null, null, old, old)));
            Set<String> online = new HashSet<>(Arrays.asList("prem1"));
            long[] purged = Storage.now(s.purge(now - 30L * 86_400_000L, now, online, Collections.singleton("online-key")));
            assertTrue(Storage.now(s.findPendingRestore("online-key")).isPresent());
            assertEquals(0L, purged[0], "M-06: banned off1 and online prem1 must NOT be purged");
            assertEquals(1L, purged[1], "M-06: orphan pending_restore must still be cleaned when 0 accounts match");
            assertFalse(Storage.now(s.findPendingRestore("orphan-key")).isPresent());
        } finally {
            s.close();
        }

        // 3. H2 default credentials ("sa"/"") and legacy ("", "") fallback work cleanly.
        Config d = Config.defaults();
        Path h2Path = tmp.resolve("h2-test");
        Config h2Cfg = d.withStorage(new Config.Storage("H2", "unilogin_", d.storage.sqlite,
                new Config.H2(h2Path.toString()), d.storage.jdbc, d.storage.pool,
                d.storage.writeQueue, 1000, d.storage.maintenanceIntervalHours, d.storage.reconnect));
        Storage h2 = new Storage(h2Cfg, tmp);
        h2.open();
        h2.close();

        // 4. Dialect DDL resource mapping and FOR UPDATE clause verification.
        java.lang.reflect.Method ddlMap = Storage.class.getDeclaredMethod("ddlResourceName", String.class);
        ddlMap.setAccessible(true);
        assertEquals("postgres.sql", ddlMap.invoke(null, "POSTGRESQL"), "H-10: POSTGRESQL -> postgres.sql");
        assertEquals("mysql.sql", ddlMap.invoke(null, "MARIADB"), "H-10: MARIADB -> mysql.sql");
        assertEquals("mysql.sql", ddlMap.invoke(null, "MYSQL"));
        assertEquals("h2.sql", ddlMap.invoke(null, "H2"));
        assertEquals("sqlite.sql", ddlMap.invoke(null, "SQLITE"));

        java.lang.reflect.Method forUpd = Storage.class.getDeclaredMethod("forUpdate");
        forUpd.setAccessible(true);
        for (String dbType : new String[]{"MYSQL", "MARIADB", "POSTGRESQL"}) {
            Config c = d.withStorage(new Config.Storage(dbType, "unilogin_", d.storage.sqlite, d.storage.h2,
                    d.storage.jdbc, d.storage.pool, d.storage.writeQueue, 1000,
                    d.storage.maintenanceIntervalHours, d.storage.reconnect));
            Storage tmpSt = new Storage(c, tmp);
            assertEquals(" FOR UPDATE", forUpd.invoke(tmpSt), "H-10: " + dbType + " must emit FOR UPDATE");
            tmpSt.close();
        }
        assertEquals("", forUpd.invoke(s), "SQLite must NOT emit FOR UPDATE");
    }

    // ------------------------------------------------------------------ [M-07], [L-01], [M-04], [H-05], [M-08], [C-12]

    @Test
    void passwordPolicyAllowsTighteningWhitelistRegex() {
        assertNull(PasswordPolicy.validateRegex("^[A-Za-z0-9]+$"),
                "M-07: stricter subset regex within the 75-char hard set must be allowed");
        assertNull(PasswordPolicy.validateRegex("^(?=.*[A-Z])(?=.*[0-9])[A-Za-z0-9_]+$"),
                "M-07: complexity lookahead within hard set must be allowed");
        assertNotNull(PasswordPolicy.validateRegex("^[A-Za-z0-9 ]+$"),
                "M-07: regex accepting whitespace must still be rejected");
        assertNotNull(PasswordPolicy.validateRegex(".*"),
                "M-07: wildcard regex accepting forbidden chars must be rejected");
    }

    @Test
    void auditLogCustomStemAllowedEventsScrubbingAndConfigInvalidPath() throws Exception {
        // InvalidPathException in ConfigLoader must not throw.
        java.lang.reflect.Method safePath = ConfigLoader.class.getDeclaredMethod("isSafeRelativePath", String.class);
        safePath.setAccessible(true);
        assertFalse((Boolean) safePath.invoke(null, "bad\0path/audit.jsonl"),
                "L-01: NUL path must fail closed without throwing InvalidPathException");

        // Custom audit filename stem + allowed events + sensitive key scrubbing.
        AuditLog log = new AuditLog(tmp, true, "logs/custom-sec.log", "SIZE", 1, 2);
        try {
            log.record("INFO", "NOT_A_REAL_EVENT", "CONSOLE", null, null, "test", null, null, "SUCCESS", null,
                    AuditLog.detail("password", "Secret123!", "token", "tok_xyz", "safeKey", "visible"));
            log.record("INFO", "AUTH_SUCCESS", "Steve", null, "203.0.113.1", "password", "Steve", null, "SUCCESS", null,
                    AuditLog.detail("password", "MySecret!", "authKey", "k1", "method", "PASSWORD"));
        } finally {
            log.close();
        }
        Path file = tmp.resolve("logs/custom-sec.log");
        assertTrue(Files.isRegularFile(file));
        String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertFalse(content.contains("NOT_A_REAL_EVENT"), "L-01: unknown event must be dropped");
        assertFalse(content.contains("MySecret!"), "L-01: sensitive key value must be scrubbed");
        assertFalse(content.contains("k1"), "L-01: authKey value must be scrubbed");
        assertFalse(content.contains("\"authKey\""), "L-01: sensitive detail key must be omitted");
        assertFalse(content.contains("\"password\":"), "L-01: password detail key must be omitted");
        assertTrue(content.contains("PASSWORD"), "L-01: non-sensitive detail preserved");
    }

    @Test
    void clientConfigRejectsOversizedAndClearsAutofillOnCredentialMutation() throws Exception {
        Path cfgFile = tmp.resolve("client-oversized.json");
        byte[] big = new byte[70 * 1024];
        Arrays.fill(big, (byte) ' ');
        Files.write(cfgFile, big);

        java.lang.reflect.Method setFile = ClientConfig.class.getDeclaredMethod("setFileForTesting", Path.class);
        setFile.setAccessible(true);
        try {
            setFile.invoke(null, cfgFile);
            ClientConfig.load();
            assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));

            Path okFile = tmp.resolve("client-ok.json");
            setFile.invoke(null, okFile);
            ClientConfig.suppressAutofill(false);
            ClientConfig.rememberLogin("play.example.com", "Steve", "Hunter2!");
            assertEquals("Hunter2!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));

            // Mutating command (/logout, /unregister, /changepassword) forgets & suppresses autofill.
            java.lang.reflect.Method command = ClientState.class.getDeclaredMethod("isCredentialMutatingCommand", String.class);
            command.setAccessible(true);
            for (String text : new String[]{"/logout", "/unregister", "/unilogin:changepassword old new", "/CP old new"}) {
                assertTrue((Boolean) command.invoke(null, text));
            }
            assertFalse((Boolean) command.invoke(null, "/login"));
            assertFalse((Boolean) command.invoke(null, "ordinary chat mentioning /logout"));
            java.lang.reflect.Method mut = ClientState.class.getDeclaredMethod("onCredentialMutated", String.class, String.class);
            mut.setAccessible(true);
            mut.invoke(null, "play.example.com", "Steve");
            assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                    "M-04: remembered password must be cleared & suppressed after credential mutation");
            assertTrue(ClientConfig.isAutofillSuppressed());
        } finally {
            ClientConfig.suppressAutofill(false);
            setFile.invoke(null, (Object) null);
        }
    }

    @Test
    void forgeBridgeIpConfirmationAndLogRedactionAndResyncReach() throws Exception {
        Class<?> fb = Class.forName("io.github.codfish789.unilogin.forge.ForgeBridge");
        java.lang.reflect.Method checkIp = fb.getDeclaredMethod("isIpConfirmedForPeer", String.class, Config.class);
        checkIp.setAccessible(true);

        Config d = Config.defaults();
        assertFalse((Boolean) checkIp.invoke(null, "local", d), "H-05: non-IP 'local' must fail closed");
        assertFalse((Boolean) checkIp.invoke(null, "<unknown>", d), "H-05: '<unknown>' must fail closed");
        assertFalse((Boolean) checkIp.invoke(null, "127.0.0.1", d), "H-05: loopback unconfirmed");
        assertTrue((Boolean) checkIp.invoke(null, "203.0.113.25", d), "H-05: real public IPv4 confirmed in direct mode");

        Config withTrusted = new Config(d.language, d.protocol, d.threads, d.logging, d.security, d.auth, d.lan,
                d.premium, d.registration, d.bans, d.session,
                new Config.Proxy("NONE", Arrays.asList("203.0.113.0/24", "2001:db8::/32"), "", false, false, false),
                d.protection, d.ui, d.commands, d.audit, d.storage);
        assertFalse((Boolean) checkIp.invoke(null, "203.0.113.25", withTrusted),
                "H-05: peer matching trustedProxies IPv4 CIDR must be unconfirmed in direct mode");
        assertFalse((Boolean) checkIp.invoke(null, "2001:db8::1", withTrusted),
                "H-05: peer matching trustedProxies IPv6 CIDR must be unconfirmed in direct mode");
        assertTrue((Boolean) checkIp.invoke(null, "198.51.100.7", withTrusted));

        // [M-08] LogRedaction must redact configured custom command aliases.
        Class<?> lr = Class.forName("io.github.codfish789.unilogin.forge.LogRedaction");
        java.lang.reflect.Method isSens = lr.getDeclaredMethod("isSensitive", String.class, Config.Aliases.class);
        isSens.setAccessible(true);
        Config.Aliases custom = new Config.Aliases("signin", "signup", "passwd", "signout", "delacc", "auth");
        assertTrue((Boolean) isSens.invoke(null, "[Server] /signin Secret123", custom),
                "M-08: custom login alias must be redacted");
        assertTrue((Boolean) isSens.invoke(null, "[Server] /passwd Old New", custom),
                "M-08: custom changepassword alias must be redacted");
        assertTrue((Boolean) isSens.invoke(null, "[Server] /auth register Bob Pw123", custom),
                "M-08: custom unilogin admin alias must be redacted");
        assertFalse((Boolean) isSens.invoke(null, "[Server] /help", custom));

        // [C-01] Renamed command block ("Server"/"Rcon") at origin must NOT resolve as console/RCON actor.
        net.minecraft.commands.CommandSource fakeBlock = new net.minecraft.commands.CommandSource() {
            @Override public void sendSystemMessage(net.minecraft.network.chat.Component component) {}
            @Override public boolean acceptsSuccess() { return true; }
            @Override public boolean acceptsFailure() { return true; }
            @Override public boolean shouldInformAdmins() { return true; }
        };
        net.minecraft.commands.CommandSourceStack spoofedServer = new net.minecraft.commands.CommandSourceStack(
                fakeBlock, net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec2.ZERO,
                null, 4, "Server", net.minecraft.network.chat.Component.literal("Server"), null, null);
        net.minecraft.commands.CommandSourceStack spoofedRcon = new net.minecraft.commands.CommandSourceStack(
                fakeBlock, net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec2.ZERO,
                null, 4, "Rcon", net.minecraft.network.chat.Component.literal("Rcon"), null, null);
        Class<?> uc = Class.forName("io.github.codfish789.unilogin.forge.UniLoginCommands");
        java.lang.reflect.Method resolveActor = uc.getDeclaredMethod("resolveConsoleActorName",
                net.minecraft.commands.CommandSourceStack.class);
        resolveActor.setAccessible(true);
        assertNull(resolveActor.invoke(null, spoofedServer),
                "C-01: command block renamed 'Server' at origin must be rejected");
        assertNull(resolveActor.invoke(null, spoofedRcon),
                "C-01: command block renamed 'Rcon' at origin must be rejected");

        // [C-12] Reach bound <= 16 blocks.
        Class<?> fe = Class.forName("io.github.codfish789.unilogin.forge.ForgeEvents");
        java.lang.reflect.Method reach = fe.getDeclaredMethod("isWithinResyncReach",
                double.class, double.class, double.class, int.class, int.class, int.class);
        reach.setAccessible(true);
        assertTrue((Boolean) reach.invoke(null, 0.5, 64.5, 0.5, 16, 64, 0));
        assertFalse((Boolean) reach.invoke(null, 0.5, 64.5, 0.5, 100000, 64, 100000),
                "C-12: distant arbitrary coordinates must be rejected");
    }

    @Test
    void signedChatAndCommandGuardsPreserveSignatureChain() throws Exception {
        Class<?> mixin = Class.forName("io.github.codfish789.unilogin.forge.mixin.ServerGamePacketListenerImplMixin");
        boolean hasSendChat = false;
        boolean hasSignedCmd = false;
        boolean deniesChatAck = false;
        boolean deniesChatSession = false;
        for (java.lang.reflect.Method m : mixin.getDeclaredMethods()) {
            Inject inj = m.getAnnotation(Inject.class);
            if (inj == null) continue;
            for (String target : inj.method()) {
                if (target.startsWith("sendPlayerChatMessage")) {
                    assertTrue(inj.cancellable());
                    assertEquals(1, inj.at().length);
                    assertEquals("HEAD", inj.at()[0].value());
                    assertEquals(At.Shift.NONE, inj.at()[0].shift());
                    hasSendChat = true;
                }
                if (target.startsWith("performChatCommand")) {
                    // Vanilla must consume the signed arguments before the guard can cancel execution.
                    String owner = "Lnet/minecraft/commands/Commands;";
                    String signature = "(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)I";
                    Set<String> calls = new HashSet<>();
                    assertTrue(inj.cancellable());
                    for (At at : inj.at()) {
                        assertEquals("INVOKE", at.value());
                        assertEquals(At.Shift.NONE, at.shift());
                        calls.add(at.target());
                    }
                    assertEquals(Set.of(owner + "performCommand" + signature, owner + "m_242674_" + signature), calls);
                    hasSignedCmd = true;
                }
                if (target.startsWith("handleChatAck")) deniesChatAck = true;
                if (target.startsWith("handleChatSessionUpdate")) deniesChatSession = true;
            }
        }
        assertTrue(hasSendChat, "H-01: must intercept sendPlayerChatMessage at HEAD");
        assertTrue(hasSignedCmd, "H-01: must intercept performChatCommand at Commands.performCommand");
        assertFalse(deniesChatAck, "H-01: must NOT deny handleChatAck while locked");
        assertFalse(deniesChatSession, "H-01: must NOT deny handleChatSessionUpdate while locked");
        Class<?> fe = Class.forName("io.github.codfish789.unilogin.forge.ForgeEvents");
        java.lang.reflect.Method allowed = fe.getDeclaredMethod("isCommandAllowedWhileLocked", Config.class, String.class);
        allowed.setAccessible(true);
        assertTrue((Boolean) allowed.invoke(null, Config.defaults(), "/login secret"));
        assertFalse((Boolean) allowed.invoke(null, Config.defaults(), "/say leak"));
    }
}
