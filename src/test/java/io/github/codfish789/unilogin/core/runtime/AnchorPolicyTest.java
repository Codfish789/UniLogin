package io.github.codfish789.unilogin.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.storage.Storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * task-158 P1 anchor fix: every anchor capture point (initial join, onRespawn, pending-restore,
 * mode re-anchor, /logout) must go through {@code bridge.safeAnchorY} so a locked player is
 * anchored on safe ground (feet Y of the highest solid block with two passable blocks above; no
 * ground => raw Y). Previously only /logout did; initial join / onRespawn used the raw position Y
 * which could leave the player hovering one block above ground → vanilla "floating too long"
 * kick. This test drives AuthManager with a fake bridge whose safeAnchorY returns a distinct
 * value and verifies that initial join and onRespawn adopt it (standing raw Y is returned
 * unchanged when safeAnchorY says so).
 */
class AnchorPolicyTest {
    @TempDir
    Path tmp;

    static final class FakeBridge implements RuntimeBridge {
        final UUID uuid;
        final String name;
        final ConcurrentLinkedQueue<Runnable> main = new ConcurrentLinkedQueue<>();
        final CopyOnWriteArrayList<String> chats = new CopyOnWriteArrayList<>();
        volatile double x = 12.5;
        volatile double y = 64.0;
        volatile double z = -8.5;
        volatile double safeY = 63.0;
        volatile int safeCalls = 0;
        volatile double lastSafeArgY = Double.NaN;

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
        }

        public void chat(UUID playerId, String legacyText) {
            chats.add(legacyText);
        }

        public void disconnect(UUID playerId, String legacyText) {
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
            return true;
        }

        public String dimension(UUID playerId) {
            return "minecraft:overworld";
        }

        public double[] position(UUID playerId) {
            return new double[]{x, y, z, 0.0F, 0.0F};
        }

        public byte[] captureInventoryGzip(UUID playerId) {
            return null;
        }

        public boolean restoreInventoryGzip(UUID playerId, byte[] gzip) {
            return false;
        }

        public boolean teleport(UUID playerId, String dim, double x, double y, double z, float yaw, float pitch) {
            this.x = x;
            this.y = y;
            this.z = z;
            return true;
        }

        @Override
        public double safeAnchorY(UUID playerId, double x, double y, double z) {
            safeCalls++;
            lastSafeArgY = y;
            return safeY;
        }
    }

    private FakeBridge bridge;
    private AuthManager manager;
    private Storage storage;
    private AuditLog audit;
    private final String name = "AnchorTester";
    private final UUID uuid = UUID.fromString(AuthManager.offlineUuid("AnchorTester"));

    @BeforeEach
    void setUp() {
        Config base = Config.defaults();
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(tmp.resolve("anchor.db").toString(), 5000, "NORMAL", 1000),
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

    private void pumpUntilAnchor() throws Exception {
        long deadline = System.currentTimeMillis() + 8000L;
        while (System.currentTimeMillis() < deadline) {
            Runnable r;
            while ((r = bridge.main.poll()) != null) {
                r.run();
            }
            if (manager.anchor(uuid) != null) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("anchor was not captured after join");
    }

    @Test
    void initialJoinAnchorUsesSafeAnchorY() throws Exception {
        bridge.y = 64.0;      // raw position one block above the standable ground
        bridge.safeY = 63.0;  // safeAnchorY finds ground top 62 => feet 63
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntilAnchor();
        double[] a = manager.anchor(uuid);
        assertNotNull(a);
        assertEquals(63.0, a[1], 1e-9, "initial join anchor must use safeAnchorY (grounded), not raw y=64");
        assertEquals(64.0, bridge.lastSafeArgY, 1e-9, "safeAnchorY receives the raw position y");
        assertTrue(bridge.safeCalls >= 1, "safeAnchorY must be called for initial join");
    }

    @Test
    void onRespawnAnchorUsesSafeAnchorY() throws Exception {
        bridge.y = 64.0;
        bridge.safeY = 63.0;
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntilAnchor();
        assertEquals(63.0, manager.anchor(uuid)[1], 1e-9);

        // Respawn in mid-air / at a spawn point whose raw Y is not the ground: anchor must land.
        bridge.y = 90.0;
        bridge.safeY = 81.0;
        int before = bridge.safeCalls;
        manager.onRespawn(uuid);
        double[] a = manager.anchor(uuid);
        assertEquals(81.0, a[1], 1e-9, "onRespawn anchor must use safeAnchorY");
        assertEquals(90.0, bridge.lastSafeArgY, 1e-9);
        assertTrue(bridge.safeCalls > before, "safeAnchorY called on respawn");
    }

    @Test
    void standingPlayerAnchorKeepsRawY() throws Exception {
        bridge.y = 70.0;
        bridge.safeY = 70.0; // SAFE ground is exactly the feet position: standing player unchanged
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntilAnchor();
        assertEquals(70.0, manager.anchor(uuid)[1], 1e-9);
    }
}
