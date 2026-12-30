package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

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
import io.github.codfish789.unilogin.core.password.PasswordHasher;
import io.github.codfish789.unilogin.core.password.PasswordPolicy;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.isolation.ProtectionPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.runtime.LockedVitals;
import io.github.codfish789.unilogin.core.runtime.RuntimeBridge;
import io.github.codfish789.unilogin.core.storage.Account;
import io.github.codfish789.unilogin.core.storage.PendingRestore;
import io.github.codfish789.unilogin.core.storage.Storage;
import io.github.codfish789.unilogin.core.storage.StorageException;
import io.github.codfish789.unilogin.fabric.FabricBridge;
import io.github.codfish789.unilogin.fabric.UniLoginChannelGuard;
import io.github.codfish789.unilogin.fabric.UniLoginCommands;

import net.minecraft.network.packet.s2c.play.BossBarS2CPacket;
import net.minecraft.server.command.Console;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Comprehensive unit tests for all 1.13.2-Fabric audit remediation findings (C-01..L-04).
 */
class AuditRemediationTest {
    @TempDir
    Path tmp;

    private static final class Frame {
        final int type;
        final byte[] data;

        Frame(int type, byte[] data) {
            this.type = type;
            this.data = data;
        }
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

        final Queue<Runnable> main = new ConcurrentLinkedQueue<>();
        final List<Frame> sent = new CopyOnWriteArrayList<>();
        final List<String> chats = new CopyOnWriteArrayList<>();
        final List<String> disconnects = new CopyOnWriteArrayList<>();
        final AtomicInteger clearTitles = new AtomicInteger();
        final AtomicInteger infoResyncs = new AtomicInteger();
        final AtomicReference<byte[]> restoredGzip = new AtomicReference<>();
        volatile byte[] capturedGzip;
        double x = 10.5;
        volatile long clock = System.currentTimeMillis();
        final UUID playerId;
        final String name;

        TestBridge(UUID playerId, String name) {
            this.playerId = playerId;
            this.name = name;
        }

        void drain() {
            Runnable r;
            while ((r = main.poll()) != null) {
                r.run();
            }
        }

        @Override public long now() { return clock; }
        @Override public void runOnMain(Runnable task) { main.add(task); }
        @Override public void sendFrame(UUID id, int type, byte[] frame) { sent.add(new Frame(type, frame)); }
        @Override public void chat(UUID id, String text) { chats.add(text); }
        @Override public void disconnect(UUID id, String text) { disconnects.add(text); }
        @Override public boolean isOnline(UUID id) { return playerId.equals(id); }
        @Override public UUID findOnlineUuid(String lower) { return name.equalsIgnoreCase(lower) ? playerId : null; }
        @Override public int opLevel(UUID id) { return 0; }
        @Override public String playerIp(UUID id) { return "203.0.113.42"; }
        @Override public boolean isIpConfirmed(UUID id) { return true; }
        @Override public String dimension(UUID id) { return "minecraft:overworld"; }
        @Override public double[] position(UUID id) { return new double[]{x, 64.0, -4.5, 45f, 0f}; }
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
        @Override public byte[] captureInventoryGzip(UUID id) { return capturedGzip; }
        @Override public boolean restoreInventoryGzip(UUID id, byte[] gzip) {
            // Verify the received bytes are valid GZIP (C-03: not already decompressed).
            try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gzip))) {
                byte[] buf = new byte[64];
                int n = in.read(buf);
                if (n <= 0) {
                    return false;
                }
            } catch (Exception e) {
                return false;
            }
            restoredGzip.set(gzip);
            return true;
        }
        @Override public boolean teleport(UUID id, String d, double x, double y, double z, float yaw, float pitch) {
            this.x = x;
            return true;
        }
        @Override public void clearReminderTitle(UUID id) { clearTitles.incrementAndGet(); }
        @Override public void onAuthInfoResync(UUID id) { infoResyncs.incrementAndGet(); }
    }

    private static byte[] gzip(byte[] raw) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(raw);
        }
        return out.toByteArray();
    }

    private static Config sqliteConfig(Path db, boolean autoLogin, boolean invBackup, int maxFailures) {
        return sqliteConfig(db, autoLogin, invBackup, maxFailures, false);
    }

    private static Config sqliteConfig(Path db, boolean autoLogin, boolean invBackup, int maxFailures, boolean safeSpawn) {
        Config b = Config.defaults();
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(db.toString(), 5000, "NORMAL", 1000),
                b.storage.h2, b.storage.jdbc, b.storage.pool, b.storage.writeQueue, 10000, 24, b.storage.reconnect);
        Config.Registration reg = new Config.Registration(true, autoLogin, 0, Collections.emptyList());
        Config.Protection prot = new Config.Protection(true, true, true, true,
                new Config.Blindness(false), new Config.InventoryBackup(invBackup), new Config.SafeSpawn(safeSpawn));
        Config.Auth auth = new Config.Auth(false, maxFailures);
        Config.ProtocolCfg proto = new Config.ProtocolCfg(60000, 20, 60, 0, 1, 2048, 32, 0, 0, "title", "lockdown");
        return new Config(b.language, proto, b.threads, b.logging, b.security, auth, b.lan, b.premium,
                reg, b.bans, b.session, b.proxy, prot, b.ui, b.commands, b.audit, st);
    }

    private void pumpUntil(TestBridge bridge, java.util.function.BooleanSupplier cond, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            bridge.drain();
            if (cond.getAsBoolean()) {
                return;
            }
            Thread.sleep(15);
        }
        bridge.drain();
        assertTrue(cond.getAsBoolean(), "condition timed out");
    }

    @Test
    void c01_strictNonPlayerAdminValidationAndActorNaming() throws Exception {
        // Fake/spoofed object (command block, function, etc.) is rejected even at level 4.
        assertFalse(UniLoginCommands.isAuthorizedNonPlayerSource(null, new Object(), true));
        assertFalse(UniLoginCommands.isAuthorizedNonPlayerSource(null, null, true));
        // Real RCON Console is accepted only with level 4 and null entity, and named RCON.
        Console rcon = new Console(null);
        assertTrue(UniLoginCommands.isAuthorizedNonPlayerSource(null, rcon, true));
        assertFalse(UniLoginCommands.isAuthorizedNonPlayerSource(null, rcon, false));
        assertEquals("RCON", UniLoginCommands.nonPlayerActorName(rcon));
        // Source inspection: no spoofable "Server"/"Rcon" string checks remain.
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/fabric/UniLoginCommands.java")), StandardCharsets.UTF_8);
        assertFalse(src.contains("\"Server\".equals(name)"), "must not match spoofable Server string");
        assertFalse(src.contains("\"Rcon\".equals(name)"), "must not match spoofable Rcon string");
    }

    @Test
    void c02_passwordExhaustionNeverSetsAuthenticatedAndAutoLoginFalseKeepsOfflineSource() throws Exception {
        Path db = tmp.resolve("c02.db");
        Config cfg = sqliteConfig(db, false, false, 2);
        Storage storage = new Storage(cfg, tmp);
        storage.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/audit.log", "NONE", 1, 1);
        UUID uuid = UUID.fromString(AuthManager.offlineUuid("Alice"));
        TestBridge bridge = new TestBridge(uuid, "Alice");
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("config.json"), tmp, new I18n("en_us", tmp, null),
                audit, storage, bridge);
        try {
            mgr.onPlayerJoin(uuid, "Alice", uuid, false, false);
            pumpUntil(bridge, () -> bridge.sent.stream().anyMatch(f -> f.type == Protocol.S2C_AUTH_CHALLENGE), 8000);
            mgr.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO, ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_GUI, "1.0.0"));
            bridge.drain();
            // Register with autoLoginOnRegister=false: session.authSource must be OFFLINE (never PREMIUM_VERIFIED).
            mgr.handleSelfCommand(uuid, "register", "GoodPass123 GoodPass123");
            pumpUntil(bridge, () -> bridge.sent.stream().filter(f -> f.type == Protocol.S2C_AUTH_CHALLENGE).count() >= 2, 12000);
            assertEquals(AuthState.UNAUTHENTICATED, mgr.getAuthState(uuid));
            java.lang.reflect.Field sessionsField = AuthManager.class.getDeclaredField("sessions");
            sessionsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.Map<UUID, AuthManager.Session> sessMap = (java.util.Map<UUID, AuthManager.Session>) sessionsField.get(mgr);
            assertEquals(AuthSource.OFFLINE, sessMap.get(uuid).authSource,
                    "C-02: offline register with autoLogin=false must not set PREMIUM_VERIFIED");

            // Exhaust 2 wrong protocol passwords -> must disconnect, stay UNAUTHENTICATED (never AUTHENTICATED).
            for (int attempt = 1; attempt <= 2; attempt++) {
                Frame chFrame = null;
                for (Frame f : bridge.sent) {
                    if (f.type == Protocol.S2C_AUTH_CHALLENGE) {
                        chFrame = f;
                    }
                }
                assertNotNull(chFrame);
                Messages.Challenge ch = ProtocolCodec.parseChallenge(chFrame.data);
                AuthSubmitCrypto.BuiltSubmit built = AuthSubmitCrypto.buildSubmit(
                        Crypto.parseRsaPublicKeySpki(ch.rsaPublicKeyDer), ch.nonce, attempt + 100L,
                        Protocol.ACTION_LOGIN, "Alice", "WrongPass999".getBytes(StandardCharsets.UTF_8));
                int before = bridge.sent.size();
                mgr.handleClientFrame(uuid, Protocol.C2S_AUTH_SUBMIT, built.appFrame);
                final int prev = before;
                pumpUntil(bridge, () -> bridge.sent.size() > prev, 10000);
                assertFalse(mgr.isAuthenticated(uuid), "C-02: failed attempt must never become AUTHENTICATED");
                assertEquals(AuthState.UNAUTHENTICATED, mgr.getAuthState(uuid));
            }
            assertFalse(bridge.disconnects.isEmpty(), "exhausted attempts must disconnect");
            assertTrue(mgr.isLocked(uuid), "closing unauthenticated session stays locked until quit");
        } finally {
            mgr.shutdown();
            audit.close();
            storage.close();
        }
    }

    @Test
    void c03_h02_c11_inventoryRestoreWithoutDoubleGzipAndAdminForceLoginAndShutdown() throws Exception {
        Path db = tmp.resolve("c03.db");
        Config cfg = sqliteConfig(db, true, true, 3);
        Storage storage = new Storage(cfg, tmp);
        storage.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/audit.log", "NONE", 1, 1);
        UUID uuid = UUID.fromString(AuthManager.offlineUuid("Bob"));
        TestBridge bridge = new TestBridge(uuid, "Bob");
        byte[] sampleGzip = gzip("VALID_NBT_PAYLOAD".getBytes(StandardCharsets.UTF_8));
        bridge.capturedGzip = sampleGzip;
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("config.json"), tmp, new I18n("en_us", tmp, null),
                audit, storage, bridge);
        try {
            // Pre-insert Bob's account so Bob is locked awaiting login and has pending_restore.
            Storage.NewAccount na = new Storage.NewAccount();
            na.usernameLower = "bob";
            na.usernameCanonical = "Bob";
            na.offlineUuid = uuid.toString();
            na.authSource = "OFFLINE";
            na.passwordHash = PasswordHasher.hash("SecretPass1!".getBytes(StandardCharsets.UTF_8), 10);
            na.registerIp = "203.0.113.42";
            na.registerTime = System.currentTimeMillis();
            na.passwordUpdatedAt = na.registerTime;
            Storage.now(storage.insertAccount(na));

            mgr.onPlayerJoin(uuid, "Bob", uuid, false, false);
            assertNotNull(bridge.vitals);
            bridge.vitals.food = 20;
            mgr.tick();
            assertEquals(8, bridge.vitals.food);
            pumpUntil(bridge, () -> bridge.sent.stream().anyMatch(f -> f.type == Protocol.S2C_AUTH_CHALLENGE), 8000);
            assertTrue(Storage.now(storage.findPendingRestore(uuid.toString())).isPresent(), "pending_restore saved on join");

            // H-02 + C-03: Admin forcelogin must restore gzip inventory without double-decompression,
            // clear reminder titles, delete pending_restore, and resync metadata.
            AuthManager.Actor console = new AuthManager.Actor(null, "RCON", null, true, 4, msg -> {});
            mgr.handleAdminCommand(console, "forcelogin Bob");
            pumpUntil(bridge, () -> mgr.isAuthenticated(uuid), 10000);
            assertNotNull(bridge.restoredGzip.get(), "C-03/H-02: restoreInventoryGzip must receive valid GZIP bytes");
            assertFalse(Storage.now(storage.findPendingRestore(uuid.toString())).isPresent(), "H-02: pending_restore deleted");
            assertTrue(bridge.infoResyncs.get() >= 1, "H-02: metadata resynced on forcelogin");

            // C-11: Logout Bob so Bob is locked again, then call shutdown() directly without prior kickAll.
            Vitals previous = bridge.vitals;
            mgr.handleSelfCommand(uuid, "logout", "");
            pumpUntil(bridge, () -> mgr.getAuthState(uuid) == AuthState.UNAUTHENTICATED, 10000);
            assertTrue(previous != bridge.vitals, "relocking must capture a new snapshot");
            int kicksBefore = bridge.disconnects.size();
            mgr.shutdown();
            assertTrue(bridge.disconnects.size() > kicksBefore, "C-11: shutdown() disconnects remaining locked sessions before clear()");
        } finally {
            audit.close();
            storage.close();
        }
    }

    @Test
    void h05_fabricBridgeNonIpFailClosedAndTrustedProxiesCidrs() {
        assertNull(FabricBridge.normalizeIp("local"));
        assertNull(FabricBridge.normalizeIp("<unknown>"));
        assertNull(FabricBridge.normalizeIp(""));
        assertNull(FabricBridge.normalizeIp("not-an-ip.example"));
        assertEquals("203.0.113.5", FabricBridge.normalizeIp("/203.0.113.5:25565"));
        assertFalse(FabricBridge.isIpConfirmedForRaw("local", Config.defaults()));
        assertFalse(FabricBridge.isIpConfirmedForRaw("<unknown>", Config.defaults()));
        assertFalse(FabricBridge.isIpConfirmedForRaw("127.0.0.1", Config.defaults()));
        assertTrue(FabricBridge.isIpConfirmedForRaw("203.0.113.5", Config.defaults()));

        assertTrue(FabricBridge.isTrustedProxy("10.0.1.55", Arrays.asList("10.0.0.0/16", "192.168.1.10")));
        assertTrue(FabricBridge.isTrustedProxy("192.168.1.10", Arrays.asList("10.0.0.0/16", "192.168.1.10")));
        assertFalse(FabricBridge.isTrustedProxy("203.0.113.5", Arrays.asList("10.0.0.0/16", "192.168.1.10")));
        assertFalse(FabricBridge.isTrustedProxy("local", Collections.singletonList("10.0.0.0/8")));
    }

    @Test
    void h09_h10_m06_storageFixes() throws Exception {
        // H-09: DDL mapping + forUpdate + unmanaged accounts rejection + guarded login + offline IP count + purge exclusions.
        assertEquals("postgres.sql", Storage.ddlResourceName("POSTGRESQL"));
        assertEquals("mysql.sql", Storage.ddlResourceName("MARIADB"));
        assertEquals("mysql.sql", Storage.ddlResourceName("MYSQL"));
        assertEquals("h2.sql", Storage.ddlResourceName("H2"));
        assertEquals("sqlite.sql", Storage.ddlResourceName("SQLITE"));

        Config b = Config.defaults();
        for (String t : new String[]{"MYSQL", "MARIADB", "POSTGRESQL"}) {
            Config c = b.withStorage(new Config.Storage(t, "unilogin_", b.storage.sqlite, b.storage.h2,
                    b.storage.jdbc, b.storage.pool, b.storage.writeQueue, 10000, 24, b.storage.reconnect));
            Storage s = new Storage(c, tmp);
            assertEquals(" FOR UPDATE", s.forUpdate(), t + " must use FOR UPDATE");
            s.close();
        }

        // Unmanaged pre-existing unilogin_accounts without unilogin_meta must fail open()!
        Path unmanagedDb = tmp.resolve("unmanaged.db");
        Class.forName("org.sqlite.JDBC");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + unmanagedDb.toString().replace('\\', '/'));
             Statement st = c.createStatement()) {
            st.execute("CREATE TABLE unilogin_accounts (id INTEGER PRIMARY KEY)");
        }
        Storage unmanaged = new Storage(sqliteConfig(unmanagedDb, true, false, 3), tmp);
        assertThrows(StorageException.class, unmanaged::open, "pre-existing accounts without meta must throw");
        unmanaged.close();

        // Test countAccountsByIp OFFLINE filter, guarded recordLoginSuccess, and purge exclusions.
        Path db = tmp.resolve("storage-audit.db");
        Storage st = new Storage(sqliteConfig(db, true, false, 3), tmp);
        st.open();
        try {
            long now = System.currentTimeMillis();
            String h = PasswordHasher.hash("ValidPass1!".getBytes(StandardCharsets.UTF_8), 10);
            Storage.NewAccount off = new Storage.NewAccount();
            off.usernameLower = "off1"; off.usernameCanonical = "Off1"; off.offlineUuid = UUID.randomUUID().toString();
            off.authSource = "OFFLINE"; off.passwordHash = h; off.registerIp = "198.51.100.7";
            off.registerTime = now - 20 * 86400000L; off.passwordUpdatedAt = off.registerTime;
            long offId = Storage.now(st.insertAccount(off));

            Storage.NewAccount prem = new Storage.NewAccount();
            prem.usernameLower = "prem1"; prem.usernameCanonical = "Prem1"; prem.uuid = UUID.randomUUID().toString();
            prem.offlineUuid = UUID.randomUUID().toString(); prem.authSource = "PREMIUM_VERIFIED";
            prem.passwordHash = null; prem.registerIp = "198.51.100.7";
            prem.registerTime = now - 20 * 86400000L;
            Storage.now(st.insertAccount(prem));

            // countAccountsByIp counts OFFLINE only.
            assertEquals(1L, Storage.now(st.countAccountsByIp("198.51.100.7")));

            // recordLoginSuccess with wrong expectedPasswordHash must fail!
            assertThrows(StorageException.class, () -> Storage.now(
                    st.recordLoginSuccess(offId, now, "198.51.100.7", false, null, 0L, null, "stale-hash")));

            // Ban off1 -> guarded recordLoginSuccess must reject banned account!
            Storage.now(st.recordFailure(offId, null, now, true, 1, 600, 3600, false, 0, 0, 0));
            assertThrows(StorageException.class, () -> Storage.now(
                    st.recordLoginSuccess(offId, now, "198.51.100.7", false, null, 0L, null, h)));

            // Purge: off1 is actively banned, prem1 is passed as online -> NEITHER is deleted!
            Storage.now(st.upsertPendingRestore(new PendingRestore("orphan-key", 999999L, "minecraft:overworld",
                    0, 64, 0, 0, 0, null, null, null, now, now)));
            Storage.now(st.upsertPendingRestore(new PendingRestore("online-key", null, "minecraft:overworld",
                    0, 64, 0, 0, 0, null, null, null, 1L, 1L)));
            long[] purged = Storage.now(st.purge(now - 5 * 86400000L, now,
                    Collections.singleton("prem1"), Collections.singleton("online-key")));
            assertTrue(Storage.now(st.findPendingRestore("online-key")).isPresent());
            assertEquals(0L, purged[0], "online and actively-banned accounts must be excluded from purge");
            assertEquals(1L, purged[1], "orphan pending_restore must be cleaned by purge");
            assertTrue(Storage.now(st.findById(offId)).isPresent());
        } finally {
            st.close();
        }

        // M-06: H2 opens with unified "sa"/"" credentials AND falls back to ""/"" on legacy DBs.
        Path legacyH2 = tmp.resolve("legacy-h2");
        Class.forName("org.h2.Driver");
        try (Connection c = DriverManager.getConnection("jdbc:h2:file:" + legacyH2.toString().replace('\\', '/'), "", "")) {
            assertNotNull(c);
        }
        Config h2Cfg = b.withStorage(new Config.Storage("H2", "unilogin_", b.storage.sqlite,
                new Config.H2(legacyH2.toString()), b.storage.jdbc, b.storage.pool, b.storage.writeQueue,
                10000, 24, b.storage.reconnect));
        Storage h2LegacyStorage = new Storage(h2Cfg, tmp);
        h2LegacyStorage.open();
        h2LegacyStorage.close();
    }

    @Test
    void h12_bossBarReflectionDoesNotCallClientOnlyMethodsAndPerInstanceTickFlag() throws Exception {
        BossBarS2CPacket pkt = new BossBarS2CPacket();
        // Verify source contains zero calls to client-only getUuid() / getAction().
        String guardSrc = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/fabric/UniLoginChannelGuard.java")), StandardCharsets.UTF_8);
        assertFalse(guardSrc.contains("packet.getUuid()"), "must not call client-only BossBarS2CPacket.getUuid()");
        assertFalse(guardSrc.contains("packet.getAction()"), "must not call client-only BossBarS2CPacket.getAction()");
        assertFalse(guardSrc.contains("original.getUuid()"), "must not call client-only BossBarS2CPacket.getUuid()");
        // Reflection helper works cleanly on an empty packet without throwing.
        assertNull(UniLoginChannelGuard.bossBarUuid(pkt));
        assertNull(UniLoginChannelGuard.bossBarAction(pkt));

        String mixinSrc = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/mixin/MinecraftServerMixin.java")), StandardCharsets.UTF_8);
        assertFalse(mixinSrc.contains("static volatile boolean unilogin$tickableAdded"), "H-12: tickableAdded must be per-instance");
        assertTrue(mixinSrc.contains("private boolean unilogin$tickableAdded"), "H-12: per-instance field present");
    }

    @Test
    void m04_m07_m09_l01_l04_hardeningChecks() throws Exception {
        // M-07: whitelistRegex may tighten the 75-char hard set, but must reject widening.
        assertNull(PasswordPolicy.validateRegex("^[A-Za-z0-9]+$"), "tightened alphanumeric regex must be valid");
        assertNull(PasswordPolicy.validateRegex("^[0-9]{6,}$"), "tightened numeric regex must be valid");
        assertNotNull(PasswordPolicy.validateRegex("^[A-Za-z0-9 ]+$"), "space widens hard set -> rejected");
        assertNotNull(PasswordPolicy.validateRegex("^.{6,}$"), "dot widens hard set -> rejected");

        // M-04: ClientConfig rejects > 64 KiB file and /logout suppresses remembered password.
        Path big = tmp.resolve("big-client.json");
        byte[] junk = new byte[70_000];
        Arrays.fill(junk, (byte) ' ');
        Files.write(big, junk);
        ClientConfig.fileOverride = big;
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));

        ClientState.reset();
        ClientState.onOutgoingChatCommand("/logout");
        assertTrue(ClientState.suppressRememberAutofill, "M-04: /logout suppresses remembered autofill");
        ClientState.reset();
        ClientState.pendingRemember = true;
        ClientState.onOutgoingChatCommand("/unilogin:unregister");
        assertTrue(ClientState.suppressRememberAutofill);
        assertFalse(ClientState.pendingRemember);
        ClientState.reset();
        ClientState.onOutgoingChatCommand("/changepassword old new");
        assertTrue(ClientState.suppressRememberAutofill, "M-04: /changepassword suppresses remembered autofill");

        // L-01: ConfigLoader catches InvalidPathException on Windows-invalid audit.path.
        Path cfgFile = tmp.resolve("bad-path-config.json");
        Files.write(cfgFile, "{\"configVersion\":1,\"audit\":{\"path\":\"logs/bad<>path?.log\"}}".getBytes(StandardCharsets.UTF_8));
        ConfigLoader.LoadResult lr = ConfigLoader.loadInitial(cfgFile);
        assertEquals("logs/unilogin-audit.log", lr.config.audit.path, "L-01: invalid audit.path falls back safely");

        // L-01: AuditLog scrubs secrets and rejects unknown events.
        Path auditPath = tmp.resolve("logs/custom-audit.log");
        AuditLog al = new AuditLog(tmp, true, "logs/custom-audit.log", "SIZE", 1, 2);
        al.record("INFO", "NOT_AN_ALLOWED_EVENT", "SYSTEM", null, null, "x", null, null, "SUCCESS", null, null);
        al.record("INFO", "ADMIN_CMD", "RCON", null, null, "setpass", "Bob", null, "SUCCESS", null,
                AuditLog.detail("password", "PlainSecret", "hash", "$unilogin$bcrypt-sha256$12$abc", "note", "ok"));
        al.close();
        String auditText = new String(Files.readAllBytes(auditPath), StandardCharsets.UTF_8);
        assertFalse(auditText.contains("NOT_AN_ALLOWED_EVENT"));
        assertFalse(auditText.contains("PlainSecret"));
        assertFalse(auditText.contains("$unilogin$bcrypt-sha256$"));
        assertTrue(auditText.contains("[REDACTED]"));

        // L-04: AutoClientProbe removed from src/main.
        assertFalse(Files.exists(Paths.get("src/main/java/io/github/codfish789/unilogin/client/AutoClientProbe.java")));
    }

    @Test
    void m09_supersededNonceReturnsExpiredAndReplayedNonceDoesNotRotateChallenge() throws Exception {
        Path db = tmp.resolve("m09.db");
        Config cfg = sqliteConfig(db, true, false, 3);
        Storage storage = new Storage(cfg, tmp);
        storage.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/audit.log", "NONE", 1, 1);
        UUID uuid = UUID.fromString(AuthManager.offlineUuid("NonceUser"));
        TestBridge bridge = new TestBridge(uuid, "NonceUser");
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("config.json"), tmp, new I18n("en_us", tmp, null),
                audit, storage, bridge);
        try {
            mgr.onPlayerJoin(uuid, "NonceUser", uuid, false, false);
            pumpUntil(bridge, () -> bridge.sent.stream().anyMatch(f -> f.type == Protocol.S2C_AUTH_CHALLENGE), 8000);
            mgr.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO, ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_GUI, "1.0.0"));
            bridge.drain();
            Messages.Challenge ch1 = ProtocolCodec.parseChallenge(bridge.sent.stream()
                    .filter(f -> f.type == Protocol.S2C_AUTH_CHALLENGE).findFirst().get().data);

            // First submit consumes ch1.nonce and produces NOT_REGISTERED + rotated ch2.
            AuthSubmitCrypto.BuiltSubmit sub1 = AuthSubmitCrypto.buildSubmit(
                    Crypto.parseRsaPublicKeySpki(ch1.rsaPublicKeyDer), ch1.nonce, 1001L,
                    Protocol.ACTION_LOGIN, "NonceUser", "SomePass123".getBytes(StandardCharsets.UTF_8));
            mgr.handleClientFrame(uuid, Protocol.C2S_AUTH_SUBMIT, sub1.appFrame);
            pumpUntil(bridge, () -> bridge.sent.stream().filter(f -> f.type == Protocol.S2C_AUTH_CHALLENGE).count() >= 2, 10000);
            Messages.Challenge ch2 = ProtocolCodec.parseChallenge(bridge.sent.stream()
                    .filter(f -> f.type == Protocol.S2C_AUTH_CHALLENGE).reduce((a, b) -> b).get().data);

            int challengesBeforeReplay = (int) bridge.sent.stream().filter(f -> f.type == Protocol.S2C_AUTH_CHALLENGE).count();
            int resultsBeforeReplay = (int) bridge.sent.stream().filter(f -> f.type == Protocol.S2C_AUTH_RESULT).count();
            // Replaying already-consumed ch1.nonce must return ERR_NONCE_REPLAYED and NOT rotate active challenge!
            AuthSubmitCrypto.BuiltSubmit replay = AuthSubmitCrypto.buildSubmit(
                    Crypto.parseRsaPublicKeySpki(ch1.rsaPublicKeyDer), ch1.nonce, 1002L,
                    Protocol.ACTION_LOGIN, "NonceUser", "SomePass123".getBytes(StandardCharsets.UTF_8));
            mgr.handleClientFrame(uuid, Protocol.C2S_AUTH_SUBMIT, replay.appFrame);
            pumpUntil(bridge, () -> bridge.sent.stream().filter(f -> f.type == Protocol.S2C_AUTH_RESULT).count() > resultsBeforeReplay, 10000);
            Messages.AuthResult replayRes = ProtocolCodec.parseAuthResult(bridge.sent.stream()
                    .filter(f -> f.type == Protocol.S2C_AUTH_RESULT).reduce((a, b) -> b).get().data);
            assertEquals(ResultCode.ERR_NONCE_REPLAYED, replayRes.code);
            int challengesAfterReplay = (int) bridge.sent.stream().filter(f -> f.type == Protocol.S2C_AUTH_CHALLENGE).count();
            assertEquals(challengesBeforeReplay, challengesAfterReplay, "M-09: ERR_NONCE_REPLAYED must not rotate active challenge");

            // Force a rotation via a bad-request/chat submit so ch2 is superseded without being consumed -> must return ERR_NONCE_EXPIRED (not REPLAYED)!
            int resBeforeSuperseded = (int) bridge.sent.stream().filter(f -> f.type == Protocol.S2C_AUTH_RESULT).count();
            mgr.handleSelfCommand(uuid, "login", "SomePass123");
            pumpUntil(bridge, () -> bridge.sent.stream().filter(f -> f.type == Protocol.S2C_AUTH_CHALLENGE).count() > challengesAfterReplay, 10000);
            AuthSubmitCrypto.BuiltSubmit stale = AuthSubmitCrypto.buildSubmit(
                    Crypto.parseRsaPublicKeySpki(ch2.rsaPublicKeyDer), ch2.nonce, 1003L,
                    Protocol.ACTION_LOGIN, "NonceUser", "SomePass123".getBytes(StandardCharsets.UTF_8));
            mgr.handleClientFrame(uuid, Protocol.C2S_AUTH_SUBMIT, stale.appFrame);
            pumpUntil(bridge, () -> bridge.sent.stream().filter(f -> f.type == Protocol.S2C_AUTH_RESULT).count() > resBeforeSuperseded, 10000);
            Messages.AuthResult staleRes = ProtocolCodec.parseAuthResult(bridge.sent.stream()
                    .filter(f -> f.type == Protocol.S2C_AUTH_RESULT).reduce((a, b) -> b).get().data);
            assertEquals(ResultCode.ERR_NONCE_EXPIRED, staleRes.code, "M-09: superseded unconsumed nonce must return ERR_NONCE_EXPIRED");
        } finally {
            mgr.shutdown();
            audit.close();
            storage.close();
        }
    }

    @Test
    void blockCorrectionChecksDistanceFromCenterWithoutIntegerOverflow() {
        assertTrue(ProtectionPolicy.isWithinResyncReach(0.5, 64.5, 0.5, 16, 64, 0));
        assertFalse(ProtectionPolicy.isWithinResyncReach(0.5, 64.5, 0.5, 16, 65, 0));
        assertFalse(ProtectionPolicy.isWithinResyncReach(0.5, 64.5, 0.5, Integer.MIN_VALUE, 64, 0));
    }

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

    private static byte[] inventoryFixture() throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream zip = new java.util.zip.GZIPOutputStream(out)) {
            zip.write(new byte[]{10, 0, 0, 9, 0, 9, 'I', 'n', 'v', 'e', 'n', 't', 'o', 'r', 'y', 10, 0, 0, 0, 0, 0});
        }
        return out.toByteArray();
    }

    @Test
    void reservedRestoreDimensionIsRetainedAndRejectedBeforeChallenge() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("reserved.db"), true, false, 3, false);
        UUID id = UUID.fromString(AuthManager.offlineUuid("Reserved"));
        TestBridge b = new TestBridge(id, "Reserved");
        Storage store = new Storage(cfg, tmp);
        store.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/reserved.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp,
                new I18n("en_us", tmp, null), audit, store, b);
        try {
            PendingRestore row = new PendingRestore(id.toString(), null, "unilogin:void",
                    26.5, 71.0, 45.5, 0, 0, null, null, null, b.now(), b.now());
            Storage.now(store.upsertPendingRestore(row));
            mgr.onPlayerJoin(id, "Reserved", id, false, false);
            pumpUntil(b, () -> !b.disconnects.isEmpty(), 8000);
            assertTrue(b.sent.stream().noneMatch(f -> f.type == Protocol.S2C_AUTH_CHALLENGE));
            assertEquals(0, b.cleared);
            assertEquals(0, b.saved);
            assertEquals(0, b.spawned);
            assertTrue(row.sameSnapshot(Storage.now(store.findPendingRestore(id.toString())).get()));
        } finally {
            mgr.shutdown();
            store.close();
            audit.close();
        }
    }

    private void exerciseSnapshot(boolean backup, boolean safeSpawn, boolean previous, boolean saveOk) throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("snap.db"), true, backup, 3, safeSpawn);
        UUID id = UUID.fromString(AuthManager.offlineUuid("SnapUser"));
        TestBridge b = new TestBridge(id, "SnapUser");
        b.allowSave = saveOk;
        byte[] snapshot = inventoryFixture();
        b.capturedGzip = backup ? snapshot : null;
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
                assertTrue(Storage.now(st.findPendingRestore(id.toString())).isPresent());
                assertEquals(previous ? 26.5 : 10.5, b.x, 0.001);
                assertEquals(backup || previous ? 1 : 0, (b.restoredGzip.get() == null ? 0 : 1));
            };
            mgr.onPlayerJoin(id, "SnapUser", id, false, false);
            pumpUntil(b, () -> b.sent.stream().anyMatch(f -> f.type == Protocol.S2C_AUTH_CHALLENGE), 8000);
            assertEquals(backup ? 1 : 0, b.cleared);
            assertEquals(safeSpawn ? 1 : 0, b.spawned);
            assertEquals(safeSpawn ? 100.5 : 10.5, mgr.anchor(id)[0], 0.001);
            assertEquals(0, b.saved);
            PendingRestore row = Storage.now(st.findPendingRestore(id.toString())).get();
            assertEquals(previous ? 26.5 : 10.5, row.posX, 0.001);
            assertTrue(java.util.Arrays.equals(backup || previous ? snapshot : null, row.inventoryBackup));
            mgr.handleClientFrame(id, Protocol.C2S_CLIENT_HELLO, ProtocolCodec.clientHello("en_us", 1, "1.0.0"));
            Frame frame = b.sent.stream().filter(f -> f.type == Protocol.S2C_AUTH_CHALLENGE).findFirst().get();
            Messages.Challenge ch = ProtocolCodec.parseChallenge(frame.data);
            AuthSubmitCrypto.BuiltSubmit built = AuthSubmitCrypto.buildSubmit(
                    Crypto.parseRsaPublicKeySpki(ch.rsaPublicKeyDer), ch.nonce, 196L, Protocol.ACTION_REGISTER,
                    "SnapUser", "GoodPass_123".getBytes(StandardCharsets.UTF_8));
            mgr.handleClientFrame(id, Protocol.C2S_AUTH_SUBMIT, built.appFrame);
            pumpUntil(b, () -> !b.disconnects.isEmpty() || mgr.getAuthState(id) == AuthState.AUTHENTICATED, 12000);
            assertEquals(1, b.saved);
            if (!saveOk) {
                assertFalse(b.disconnects.isEmpty());
                assertFalse(mgr.getAuthState(id) == AuthState.AUTHENTICATED);
                assertTrue(row.sameSnapshot(Storage.now(st.findPendingRestore(id.toString())).get()));
                return;
            }
            assertEquals(AuthState.AUTHENTICATED, mgr.getAuthState(id));
            assertFalse(Storage.now(st.findPendingRestore(id.toString())).isPresent());
            mgr.handleSelfCommand(id, "logout", "");
            pumpUntil(b, () -> mgr.isLocked(id), 12000);
            assertEquals(backup ? 1 : 0, b.cleared);
            assertEquals(safeSpawn ? 1 : 0, b.spawned);
            assertEquals(previous ? 26.5 : 10.5, b.x, 0.001);
            assertFalse(Storage.now(st.findPendingRestore(id.toString())).isPresent());
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }

    @Test
    void captureFailureLeavesLiveInventoryUntouchedAndDoesNotSendChallenge() throws Exception {
        Config cfg = sqliteConfig(tmp.resolve("capture.db"), true, true, 3);
        UUID id = UUID.fromString(AuthManager.offlineUuid("Capture"));
        TestBridge b = new TestBridge(id, "Capture");
        Storage st = new Storage(cfg, tmp);
        st.open();
        AuditLog audit = new AuditLog(tmp, false, "logs/capture.jsonl", "NONE", 10, 1);
        AuthManager mgr = new AuthManager(cfg, tmp.resolve("cfg.json"), tmp, new I18n("en_us", tmp, null), audit, st, b);
        try {
            mgr.onPlayerJoin(id, "Capture", id, false, false);
            pumpUntil(b, () -> !b.disconnects.isEmpty(), 12000);
            assertEquals(0, b.cleared);
            assertEquals(0, b.saved);
            assertFalse(Storage.now(st.findPendingRestore(id.toString())).isPresent());
            assertTrue(b.sent.stream().noneMatch(m -> m.type == Protocol.S2C_AUTH_CHALLENGE));
        } finally {
            mgr.shutdown();
            st.close();
            audit.close();
        }
    }
}
