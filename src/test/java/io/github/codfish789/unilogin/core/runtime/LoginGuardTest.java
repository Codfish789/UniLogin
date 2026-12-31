package io.github.codfish789.unilogin.core.runtime;


import io.github.codfish789.unilogin.testutil.J8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.storage.Storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Covers the pre-Play anti-impersonation admission check used by the Forge Mixin
 * ({@code PlayerList.placeNewPlayer} HEAD): a second connection for the same UUID, the same
 * case-insensitive username or the same non-offline UUID is refused before any session mutation,
 * while the existing (locked or authenticated) session and its connection stay untouched and an
 * unrelated player is allowed through. Also checks the audit record and that a quit releases the
 * identity immediately.
 */
class LoginGuardTest {
    @TempDir
    Path tmp;

    private Storage storage;
    private AuthManager manager;
    private AuditLog audit;
    private AuthFlowTest.FakeBridge bridge;
    private Path auditFile;
    private final String name = "DupTarget";
    private final UUID uuid = UUID.fromString(AuthManager.offlineUuid("DupTarget"));
    private final String kick = "This account is already online on another connection. This connection was refused.";

    @BeforeEach
    void setUp() throws Exception {
        Config base = Config.defaults();
        auditFile = tmp.resolve("logs/unilogin-audit.log");
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(tmp.resolve("guard.db").toString(), 5000, "NORMAL", 1000),
                base.storage.h2, base.storage.jdbc, base.storage.pool, base.storage.writeQueue, 10000, 24,
                base.storage.reconnect);
        Config cfg = base.withStorage(st);
        storage = new Storage(cfg, tmp);
        storage.open();
        audit = new AuditLog(tmp, true, "logs/unilogin-audit.log", "NONE", 20, 30);
        bridge = new AuthFlowTest.FakeBridge(uuid, name);
        manager = new AuthManager(cfg, tmp.resolve("config.json"), tmp, new I18n("en_us", tmp, null), audit,
                storage, bridge);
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

    private String awaitAudit(int minEvents, String needle) throws Exception {
        long deadline = System.currentTimeMillis() + 5000L;
        String text = "";
        while (System.currentTimeMillis() < deadline) {
            if (Files.exists(auditFile)) {
                text = J8.readString(auditFile);
                int count = 0;
                int from = 0;
                while ((from = text.indexOf("\"event\":\"ALREADY_ONLINE\"", from)) >= 0) {
                    count++;
                    from++;
                }
                if (count >= minEvents && (needle == null || text.contains(needle))) {
                    return text;
                }
            }
            Thread.sleep(25);
        }
        return text;
    }

    @Test
    void duplicateIdentityIsRejectedBeforeAnySessionMutationAndExistingSessionStays() throws Exception {
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        assertTrue(manager.isLocked(uuid), "fresh non-exempt join must be locked");

        // 1) exact replay: same UUID, same name, same incoming UUID (offline or premium)
        String same = manager.preJoinReject(uuid, name, uuid);
        assertNotNull(same, "same UUID must be refused");
        assertEquals(kick, same, "refusal must use the localized alreadyOnline text");

        // 2) case-variant username => different offline UUID, same username_lower
        String variantName = "duptarget";
        UUID variantUuid = UUID.fromString(AuthManager.offlineUuid(variantName));
        assertNotEquals(uuid, variantUuid, "case variant has a distinct offline UUID");
        String viaName = manager.preJoinReject(variantUuid, variantName, variantUuid);
        assertNotNull(viaName, "case-insensitive username collision must be refused");
        assertEquals(kick, viaName);

        // 3) same non-offline UUID arriving under another display name (online-mode rename)
        UUID renamed = UUID.fromString(AuthManager.offlineUuid("DupRenamed"));
        String viaUuid = manager.preJoinReject(renamed, "DupRenamed", uuid);
        assertNotNull(viaUuid, "same incoming UUID must be refused regardless of display name");

        // 4) unrelated identity passes untouched
        UUID other = UUID.fromString(AuthManager.offlineUuid("Innocent"));
        assertNull(manager.preJoinReject(other, "Innocent", other));

        // 5) malformed input is left for the regular join validation (no early refusal here)
        assertNull(manager.preJoinReject(null, name, uuid));
        assertNull(manager.preJoinReject(other, null, other));
        assertNull(manager.preJoinReject(other, "", other));

        // 6) no session was created/overwritten and the original session is still intact
        assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
        assertTrue(manager.isLocked(uuid));
        assertTrue(bridge.disconnects.isEmpty(), "the admission check itself must never disconnect anyone");

        // 7) audit: one ALREADY_ONLINE per refusal, fixed fields, no credentials
        String auditText = awaitAudit(3, "\"reason\":\"ERR_ALREADY_ONLINE\"");
        int count = 0;
        int from = 0;
        while ((from = auditText.indexOf("\"event\":\"ALREADY_ONLINE\"", from)) >= 0) {
            count++;
            from++;
        }
        assertTrue(count >= 3, "expected one ALREADY_ONLINE record per refusal, got " + count);
        assertTrue(auditText.contains("\"action\":\"deny_online\""));
        assertTrue(auditText.contains("\"result\":\"DENIED\""));
        assertTrue(auditText.contains("\"detail\":{\"incomingUuid\":\""), "incoming UUID metadata expected");
        assertFalse(auditText.contains("E2ePass!2345"));
        int checked = 0;
        for (String line : auditText.split("\\R")) {
            if (!line.contains("ALREADY_ONLINE")) {
                continue;
            }
            JsonObject rec = JsonParser.parseString(line).getAsJsonObject();
            assertEquals("WARN", rec.get("level").getAsString());
            assertEquals("deny_online", rec.get("action").getAsString());
            assertEquals("DENIED", rec.get("result").getAsString());
            assertEquals("ERR_ALREADY_ONLINE", rec.get("reason").getAsString());
            assertTrue(rec.has("detail") && rec.getAsJsonObject("detail").has("incomingUuid"));
            // Pre-Play refusal: the newcomer is not a player yet, so no client IP is attributed.
            assertTrue(rec.get("actorIp").isJsonNull(), "pre-Play ALREADY_ONLINE actorIp must be null");
            checked++;
        }
        assertEquals(3, checked, "one ALREADY_ONLINE record per refused login");

        // 8) after the old player quits, the identity is immediately available again
        manager.onPlayerQuit(uuid);
        assertNull(manager.preJoinReject(uuid, name, uuid), "logout must release the identity");
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        assertTrue(manager.isLocked(uuid));
        assertNotNull(manager.preJoinReject(variantUuid, variantName, variantUuid),
                "re-joined session must be protected again");
    }

    @Test
    void exemptSessionIsNotLocked() {
        manager.onPlayerJoin(uuid, name, uuid, true, false);
        assertEquals(AuthState.EXEMPT, manager.getAuthState(uuid));
        assertFalse(manager.isLocked(uuid), "EXEMPT sessions must not be treated as locked for Tab blocking");
        // Leaving releases the identity exactly like any other session.
        manager.onPlayerQuit(uuid);
        assertNull(manager.preJoinReject(uuid, name, uuid));
    }
}
