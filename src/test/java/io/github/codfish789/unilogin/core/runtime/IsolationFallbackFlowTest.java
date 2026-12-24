package io.github.codfish789.unilogin.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.storage.Storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 1.14.4 isolation contract after the 2026-12-25 user directive: {@code void} must be defined by
 * pure data-pack JSON only (no Java dimension registration, no ModDimension, no vanilla/far-coord
 * substitute). Minecraft 1.14.4 has no data-pack custom dimensions, so void is <b>not implemented</b>
 * on this branch: the default is lockdown, and an explicit {@code isolationMode=void} falls back
 * to lockdown through {@code RuntimeBridge.supportsVoidIsolation() == false} (single startup WARN,
 * no per-tick retry, no teleport, no game-mode toggling).
 *
 * <p>Lockdown still freezes movement server-side every tick via ForgeEvents.enforceLock (anchor
 * pull-back). The void core path exists in the shared state machine but is reachable only when a
 * bridge explicitly reports support; the last test uses a fake bridge with the capability forced
 * on to prove that gate. The real 1.14.4 ForgeBridge always returns false.</p>
 */
class IsolationFallbackFlowTest {
    @TempDir
    Path tmp;

    private Storage storage;
    private AuthManager manager;
    private AuditLog audit;
    private AuthFlowTest.FakeBridge bridge;
    private final String name = "IsoUser";
    private final UUID uuid = UUID.fromString(AuthManager.offlineUuid("IsoUser"));
    private final String password = "E2ePass!2345";

    private Config build(String isolationMode) {
        Config d = Config.defaults();
        Config.ProtocolCfg proto = new Config.ProtocolCfg(d.protocol.challengeTtlMs, 0, d.protocol.authTimeoutSeconds,
                0, d.protocol.maxInFlightPerPlayer, d.protocol.maxInboundMessageBytes, d.protocol.maxUsernameBytes,
                d.protocol.guiReopenCooldownMs, d.protocol.chatReminderIntervalSeconds,
                d.protocol.chatReminderDisplay, isolationMode);
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(tmp.resolve("isolation.db").toString(), 5000, "NORMAL", 1000),
                d.storage.h2, d.storage.jdbc, d.storage.pool, d.storage.writeQueue, 10000, 24, d.storage.reconnect);
        return new Config(d.language, proto, d.threads, d.logging, d.security, d.auth, d.lan, d.premium,
                d.registration, d.bans, d.session, d.proxy, d.protection, d.ui, d.commands, d.audit, st);
    }

    private void start(String isolationMode, boolean voidSupported) throws Exception {
        Config cfg = build(isolationMode);
        storage = new Storage(cfg, tmp);
        storage.open();
        audit = new AuditLog(tmp, true, "logs/unilogin-audit.log", "NONE", 20, 30);
        bridge = new AuthFlowTest.FakeBridge(uuid, name);
        bridge.voidSupported = voidSupported;
        manager = new AuthManager(cfg, tmp.resolve("config.json"), tmp, new I18n("en_us", tmp, null), audit, storage,
                bridge);
    }

    @AfterEach
    void tearDown() {
        if (manager != null) {
            manager.kickAllUnauthenticatedForShutdown();
            manager.shutdown();
            manager.closeAudit();
            manager = null;
        }
        if (storage != null) {
            storage.close();
            storage = null;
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

    private List<AuthFlowTest.Sent> frames(int type) {
        List<AuthFlowTest.Sent> out = new ArrayList<>();
        for (AuthFlowTest.Sent s : bridge.sent) {
            if (s.type == type) {
                out.add(s);
            }
        }
        return out;
    }

    private void joinAndAwaitChallenge() throws Exception {
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !frames(Protocol.S2C_AUTH_CHALLENGE).isEmpty()
                && manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED, 8000);
    }

    @Test
    void defaultConfigIsLockdownAndKeepsPlayerInPlace() throws Exception {
        assertEquals("lockdown", Config.defaults().protocol.isolationMode,
                "1.14.4 default isolation is lockdown (void not implemented: no data-pack dimensions)");
        start(null, false);
        bridge.x = 12.5;
        bridge.y = 70.0;
        bridge.z = -4.5;
        joinAndAwaitChallenge();

        assertEquals("minecraft:overworld", bridge.dim, "default lockdown never moves the player to void");
        assertEquals(0, bridge.gameMode, "lockdown keeps the original game mode");
        assertEquals(12.5, bridge.x, 1e-9);
        assertEquals(70.0, bridge.y, 1e-9);
        assertEquals(-4.5, bridge.z, 1e-9);
        assertEquals("minecraft:overworld", manager.anchorDimension(uuid), "lockdown anchors in place");
        double[] anchor = manager.anchor(uuid);
        assertNotNull(anchor);
        assertEquals(12.5, anchor[0], 1e-9);
        assertEquals(70.0, anchor[1], 1e-9);
        assertEquals(-4.5, anchor[2], 1e-9);

        // Reminders (title + actionbar) still work in lockdown.
        manager.tick();
        pumpUntil(() -> bridge.reminderTitles.size() == 1, 3000);
        assertEquals("Register", bridge.reminderTitles.get(0));
        assertTrue(I18n.stripFormatting(bridge.reminderActionbars.get(0)).contains("Attempts left: 3"));

        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertEquals("minecraft:overworld", bridge.dim);
        assertEquals(0, bridge.gameMode);
        assertTrue(bridge.reminderClears.get() >= 1, "auth clears title/actionbar");
    }

    @Test
    void explicitVoidFallsBackToLockdownWhenPlatformHasNoVoidSupport() throws Exception {
        start("void", false);
        // Config accepts the explicit value (it is a known choice), but the bridge capability gate
        // forces the safe fallback: no Java void dimension exists on 1.14.4.
        assertEquals("void", manager.config().protocol.isolationMode);
        assertFalse(bridge.supportsVoidIsolation(), "Forge 1.14.4 bridge reports no data-pack void support");
        bridge.x = 7.5;
        bridge.y = 65.0;
        bridge.z = 9.5;
        joinAndAwaitChallenge();

        assertEquals("minecraft:overworld", bridge.dim, "explicit void must not fake a dimension: fallback to lockdown");
        assertEquals(0, bridge.gameMode, "no SPECTATOR toggle without a real void dimension");
        assertEquals(7.5, bridge.x, 1e-9);
        assertEquals(65.0, bridge.y, 1e-9);
        assertEquals(9.5, bridge.z, 1e-9);
        assertEquals("minecraft:overworld", manager.anchorDimension(uuid), "fallback anchors in place (lockdown)");

        manager.tick();
        pumpUntil(() -> bridge.reminderTitles.size() == 1, 3000);
        assertEquals("Register", bridge.reminderTitles.get(0));

        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertEquals("minecraft:overworld", bridge.dim);
        assertEquals(0, bridge.gameMode);
    }

    @Test
    void staleVoidPlayerdataIsRescuedToOverworldSpawnDefensively() throws Exception {
        // 1.14.4 never creates void playerdata, but if an old/foreign save has it, the join path
        // must still rescue the player to the overworld spawn instead of leaving them stranded.
        start("lockdown", false);
        bridge.dim = "unilogin:void";
        bridge.gameMode = 3;
        bridge.x = 99999.5;
        bridge.y = 40.0;
        bridge.z = -99999.5;
        joinAndAwaitChallenge();
        assertEquals("minecraft:overworld", bridge.dim, "stale void playerdata is rescued");
        assertEquals(0, bridge.gameMode, "rescue restores survival (not spectator)");
        assertEquals(0.5, bridge.x, 1e-9, "rescued to overworld spawn");
        assertEquals(64.0, bridge.y, 1e-9);
        assertEquals(0.5, bridge.z, 1e-9);
        assertEquals("minecraft:overworld", manager.anchorDimension(uuid));
    }

    @Test
    void voidCorePathIsReachableOnlyWhenABridgeReportsSupport() throws Exception {
        // Capability-gate proof only: a fake bridge with support forced on exercises the shared
        // state machine. The real 1.14.4 ForgeBridge always returns false, so this is NOT a claim
        // that void works on 1.14.4 (see docs/VERIFICATION.md).
        start("void", true);
        bridge.x = 12.5;
        bridge.y = 70.0;
        bridge.z = -4.5;
        joinAndAwaitChallenge();
        IsolationPolicy.VoidSpot spot = IsolationPolicy.voidSpot(uuid);
        assertEquals("unilogin:void", bridge.dim);
        assertEquals(3, bridge.gameMode);
        assertEquals(spot.x(), bridge.x, 1e-9);
        assertEquals(spot.y(), bridge.y, 1e-9);
        assertEquals(spot.z(), bridge.z, 1e-9);
        assertEquals("unilogin:void", manager.anchorDimension(uuid));
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        assertEquals("minecraft:overworld", bridge.dim, "auth returns to the original world");
        assertEquals(0, bridge.gameMode);
        assertEquals(12.5, bridge.x, 1e-9);
        assertEquals(70.0, bridge.y, 1e-9);
        assertEquals(-4.5, bridge.z, 1e-9);
    }
}
