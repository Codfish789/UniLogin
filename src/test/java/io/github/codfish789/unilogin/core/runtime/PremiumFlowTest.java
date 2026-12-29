package io.github.codfish789.unilogin.core.runtime;


import io.github.codfish789.unilogin.testutil.J8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import cn.alini.trueuuid.api.AccountStatus;
import cn.alini.trueuuid.api.TrueuuidApi;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.event.UniLoginAuthSuccessEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEvent;
import io.github.codfish789.unilogin.api.event.UniLoginRegisterEvent;
import io.github.codfish789.unilogin.api.spi.PremiumStatus;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.crypto.AuthSubmitCrypto;
import io.github.codfish789.unilogin.core.crypto.Crypto;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.password.PasswordHasher;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.storage.Account;
import io.github.codfish789.unilogin.core.storage.Storage;
import io.github.codfish789.unilogin.fabric.TrueUuidBridge;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * SCHEMA §3.3.2/§3.3.1 premium paths: SPI strong-trust auto-provision (no password), the negative
 * "no strong evidence => no auto pass / cannot set password on passwordless premium row" rules,
 * REQUIRE_ALL first-set-password, and the TrueUUID reflection bridge against an upstream API stub.
 */
class PremiumFlowTest {
    @TempDir
    java.nio.file.Path tmp;

    private Storage storage;
    private AuthManager manager;
    private AuditLog audit;
    private AuthFlowTest.FakeBridge bridge;
    private Config cfg;
    private final List<UniLoginEvent> events = new CopyOnWriteArrayList<>();

    private void setUp(String policy, String conflictPolicy) throws Exception {
        Config d = Config.defaults();
        Config.Premium prem = new Config.Premium(policy, conflictPolicy, false, false, d.premium.trueuuid, d.premium.migration);
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(tmp.resolve("premium.db").toString(), 5000, "NORMAL", 1000),
                d.storage.h2, d.storage.jdbc, d.storage.pool, d.storage.writeQueue, 10000, 24, d.storage.reconnect);
        cfg = new Config(d.language, d.protocol, d.threads, d.logging, d.security, d.auth, d.lan, prem,
                d.registration, d.bans, d.session, d.proxy, d.protection, d.ui, d.commands, d.audit, st);
        storage = new Storage(cfg, tmp);
        storage.open();
        audit = new AuditLog(tmp, true, "logs/unilogin-audit.log", "NONE", 20, 30);
    }

    private AuthManager newManager(AuthFlowTest.FakeBridge b) {
        bridge = b;
        manager = new AuthManager(cfg, tmp.resolve("config.json"), tmp, new I18n("en_us", tmp, null), audit, storage, bridge);
        manager.addEventListener(events::add);
        return manager;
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

    private void pumpFor(long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            Runnable r;
            while ((r = bridge.main.poll()) != null) {
                r.run();
            }
            Thread.sleep(10);
        }
    }

    private boolean hasSent(int type) {
        for (AuthFlowTest.Sent s : bridge.sent) {
            if (s.type == type) {
                return true;
            }
        }
        return false;
    }

    private Messages.Challenge latestChallenge() {
        for (int i = bridge.sent.size() - 1; i >= 0; i--) {
            if (bridge.sent.get(i).type == Protocol.S2C_AUTH_CHALLENGE) {
                try {
                    return ProtocolCodec.parseChallenge(bridge.sent.get(i).frame);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
        }
        return null;
    }

    private Messages.AuthResult latestResult() {
        for (int i = bridge.sent.size() - 1; i >= 0; i--) {
            if (bridge.sent.get(i).type == Protocol.S2C_AUTH_RESULT) {
                try {
                    return ProtocolCodec.parseAuthResult(bridge.sent.get(i).frame);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
        }
        return null;
    }

    private static PremiumVerifier spi(PremiumStatus status) {
        return new PremiumVerifier() {
            public String id() {
                return "test-spi";
            }

            public PremiumStatus getStatus(UUID playerId, String canonical) {
                return status;
            }
        };
    }

    @Test
    void spiStrongPremiumAutoProvisionsAndPassesWithoutPassword() throws Exception {
        UUID uuid = UUID.fromString("11111111-2222-4333-8444-555555555555");
        String name = "SpiPlayer";
        setUp("PREMIUM_AUTO_PASS", "DENY_CONFLICT");
        newManager(new AuthFlowTest.FakeBridge(uuid, name));
        manager.registerPremiumVerifier(spi(PremiumStatus.PREMIUM_VERIFIED));

        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 8000);

        Account a = Storage.now(storage.findByName("spiplayer")).get();
        assertEquals("PREMIUM_VERIFIED", a.authSource);
        assertEquals(uuid.toString(), a.uuid);
        assertEquals(AuthManager.offlineUuid(name), a.offlineUuid);
        assertNull(a.passwordHash, "auto-provisioned premium account has no password yet");
        assertTrue(a.lastLoginTime > 0, "PREMIUM_AUTO success updates last_login_time");
        assertEquals("203.0.113.50", a.lastLoginIp);
        assertEquals(1, a.sessionEpoch);
        assertTrue(a.sessionIp == null && a.sessionExpireTime == 0, "PREMIUM_AUTO never signs an IP session");
        assertFalse(hasSent(Protocol.S2C_AUTH_CHALLENGE), "passwordless auto pass needs no Challenge/GUI");

        // Events: PREMIUM_AUTO_PROVISION register + PREMIUM_AUTO auth success, in order.
        UniLoginRegisterEvent reg = null;
        UniLoginAuthSuccessEvent ok = null;
        for (UniLoginEvent e : events) {
            if (e instanceof UniLoginRegisterEvent && reg == null) {
                reg = (UniLoginRegisterEvent) e;
            }
            if (e instanceof UniLoginAuthSuccessEvent && ok == null) {
                ok = (UniLoginAuthSuccessEvent) e;
            }
        }
        assertNotNull(reg, "Register(PREMIUM_AUTO_PROVISION) must fire");
        assertEquals(io.github.codfish789.unilogin.api.RegistrationTrigger.PREMIUM_AUTO_PROVISION, reg.getTrigger());
        assertEquals(io.github.codfish789.unilogin.api.AuthSource.PREMIUM_VERIFIED, reg.getAuthSource());
        assertNotNull(ok, "AuthSuccess(PREMIUM_AUTO) must fire");
        assertEquals(io.github.codfish789.unilogin.api.AuthMethod.PREMIUM_AUTO, ok.getAuthMethod());
        assertEquals(io.github.codfish789.unilogin.api.AuthSource.PREMIUM_VERIFIED, ok.getAuthSource());

        // API surface
        assertTrue(manager.isAuthenticated(uuid));
        assertEquals(AuthState.AUTHENTICATED, manager.getAuthState(uuid));
        assertEquals(io.github.codfish789.unilogin.api.AuthSource.PREMIUM_VERIFIED, manager.getAuthSource(uuid));
        assertEquals(uuid, manager.getPlayerUuid(name));
        assertTrue(manager.isRegistered(name));
        assertTrue(manager.isRegisteredAsync(name).get(5, java.util.concurrent.TimeUnit.SECONDS));

        // Negative: without any strong evidence a non-offline UUID arrival must NOT auto-provision/auto-pass.
        manager.unregisterPremiumVerifier("test-spi");
        UUID uuid2 = UUID.fromString("21111111-2222-4333-8444-555555555555");
        String name2 = "NoSpiUser";
        bridge = new AuthFlowTest.FakeBridge(uuid2, name2);
        // Reuse the manager's bridge for the second player by joining through a fresh manager on the same storage.
        AuthManager m2 = new AuthManager(cfg, tmp.resolve("config.json"), tmp, new I18n("en_us", tmp, null), audit, storage, bridge);
        Runnable r;
        while ((r = bridge.main.poll()) != null) {
            r.run();
        }
        try {
            m2.onPlayerJoin(uuid2, name2, uuid2, false, false);
            pumpUntil(() -> {
                for (AuthFlowTest.Sent s : bridge.sent) {
                    if (s.type == Protocol.S2C_AUTH_CHALLENGE) {
                        return true;
                    }
                }
                return false;
            }, 8000);
            pumpFor(300);
            assertTrue(J8.isEmpty(Storage.now(storage.findByName("nospiuser"))), "no strong evidence => no auto-provision");
            assertEquals(AuthState.UNAUTHENTICATED, m2.getAuthState(uuid2), "must stay locked");
            assertFalse(m2.isAuthenticated(uuid2));
        } finally {
            m2.kickAllUnauthenticatedForShutdown();
            m2.shutdown();
        }
    }

    @Test
    void nonStrongArrivalCannotUseOrSetPasswordOnPasswordlessPremiumAccount() throws Exception {
        UUID uuid = UUID.fromString("31111111-2222-4333-8444-555555555555");
        String name = "Guarded";
        setUp("PREMIUM_AUTO_PASS", "DENY_CONFLICT");
        // Pre-create a passwordless PREMIUM_VERIFIED row (as if provisioned earlier).
        Storage.NewAccount na = new Storage.NewAccount();
        na.usernameLower = name.toLowerCase(java.util.Locale.ROOT);
        na.usernameCanonical = name;
        na.uuid = uuid.toString();
        na.offlineUuid = AuthManager.offlineUuid(name);
        na.authSource = "PREMIUM_VERIFIED";
        na.passwordHash = null;
        na.registerIp = "203.0.113.50";
        na.registerTime = System.currentTimeMillis();
        long id = Storage.now(storage.insertAccount(na));

        newManager(new AuthFlowTest.FakeBridge(uuid, name));
        // No SPI, strongPremium=false.
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> !bridge.disconnects.isEmpty(), 8000);
        pumpFor(200);
        assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));
        assertFalse(manager.isAuthenticated(uuid));
        Account a = Storage.now(storage.findById(id)).get();
        assertNull(a.passwordHash, "no strong evidence => cannot set a password on the premium row");
        assertEquals(0, a.sessionEpoch);
        for (UniLoginEvent e : events) {
            assertFalse(e instanceof UniLoginAuthSuccessEvent, "no auth success without strong evidence");
        }

        // With SPI strong evidence the same passwordless row auto-passes WITHOUT a Register event.
        manager.onPlayerQuit(uuid); // real servers fire PlayerLoggedOutEvent after the denial disconnect
        events.clear();
        manager.registerPremiumVerifier(spi(PremiumStatus.ONLINE_MODE));
        bridge.sent.clear();
        bridge.disconnects.clear();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 8000);
        Account after = Storage.now(storage.findById(id)).get();
        assertNull(after.passwordHash, "auto pass must not invent a password");
        assertTrue(after.lastLoginTime > 0);
        boolean sawRegister = false;
        boolean sawSuccess = false;
        for (UniLoginEvent e : events) {
            if (e instanceof UniLoginRegisterEvent) {
                sawRegister = true;
            }
            if (e instanceof UniLoginAuthSuccessEvent) {
                sawSuccess = ((UniLoginAuthSuccessEvent) e).getAuthMethod() == io.github.codfish789.unilogin.api.AuthMethod.PREMIUM_AUTO;
            }
        }
        assertFalse(sawRegister, "existing account auto pass is not a registration");
        assertTrue(sawSuccess, "AuthSuccess(PREMIUM_AUTO) fires");
    }

    @Test
    void requireAllKeepsLockedUntilFirstSetPasswordWithoutDuplicateAccount() throws Exception {
        UUID uuid = UUID.fromString("41111111-2222-4333-8444-555555555555");
        String name = "ReqUser";
        setUp("REQUIRE_ALL", "DENY_CONFLICT");
        newManager(new AuthFlowTest.FakeBridge(uuid, name));
        manager.registerPremiumVerifier(spi(PremiumStatus.PREMIUM_VERIFIED));

        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> latestChallenge() != null, 8000);
        Account provisioned = Storage.now(storage.findByName("requser")).get();
        assertEquals("PREMIUM_VERIFIED", provisioned.authSource);
        assertEquals(uuid.toString(), provisioned.uuid);
        assertNull(provisioned.passwordHash, "REQUIRE_ALL provisions with NULL hash and stays locked");
        assertEquals(AuthState.UNAUTHENTICATED, manager.getAuthState(uuid));

        // First-set-password through the protocol REGISTER action.
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpFor(150);
        Messages.Challenge ch = latestChallenge();
        assertNotNull(ch);
        long rid = new SecureRandom().nextLong() & Long.MAX_VALUE | 1L;
        AuthSubmitCrypto.BuiltSubmit built = AuthSubmitCrypto.buildSubmit(
                Crypto.parseRsaPublicKeySpki(ch.rsaPublicKeyDer), ch.nonce, rid, Protocol.ACTION_REGISTER, name,
                "E2ePass!2345".getBytes(StandardCharsets.UTF_8));
        manager.handleClientFrame(uuid, Protocol.C2S_AUTH_SUBMIT, built.appFrame);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 20000);
        Messages.AuthResult ar = latestResult();
        assertNotNull(ar);
        assertEquals(0, ar.code);
        assertEquals(Protocol.ACTION_REGISTER, ar.action);
        assertEquals(Protocol.AUTH_METHOD_PASSWORD, ar.authMethod);
        assertEquals(0xFF, ar.remainingAttempts);

        Account after = Storage.now(storage.findByName("requser")).get();
        assertEquals(provisioned.id, after.id, "first-set password updates the existing row; no duplicate account");
        assertEquals(provisioned.id, Storage.now(storage.findByUuid(uuid.toString())).get().id, "single account row by uuid");
        assertEquals(0, Storage.now(storage.countAccountsByIp("203.0.113.50")),
                "PREMIUM_VERIFIED account does not consume offline IP registration limit");
        assertEquals("PREMIUM_VERIFIED", after.authSource);
        assertEquals(uuid.toString(), after.uuid);
        assertTrue(after.passwordHash.startsWith("$unilogin$bcrypt-sha256$12$"));
        assertTrue(PasswordHasher.verify("E2ePass!2345".getBytes(StandardCharsets.UTF_8), after.passwordHash));
        assertTrue(after.sessionEpoch >= 1, "password success bumps session epoch");

        boolean sawRegister = false;
        boolean passwordSuccess = false;
        for (UniLoginEvent e : events) {
            if (e instanceof UniLoginRegisterEvent) {
                sawRegister = true;
            }
            if (e instanceof UniLoginAuthSuccessEvent
                    && ((UniLoginAuthSuccessEvent) e).getAuthMethod() == io.github.codfish789.unilogin.api.AuthMethod.PASSWORD) {
                passwordSuccess = true;
            }
        }
        assertFalse(sawRegister, "first-set password on an existing premium row is NOT a Register event");
        assertTrue(passwordSuccess, "AuthSuccess(PASSWORD) fires after first-set password");
    }

    @Test
    void trueUuidReflectionUsesUpstreamApiAndFailsClosed() {
        UUID id = UUID.randomUUID();
        TrueuuidApi.setStatus(AccountStatus.PREMIUM_VERIFIED);
        assertTrue(TrueUuidBridge.isStrongPremium(id));
        TrueuuidApi.setStatus(AccountStatus.ONLINE_MODE);
        assertTrue(TrueUuidBridge.isStrongPremium(id));
        TrueuuidApi.setStatus(AccountStatus.OFFLINE_FALLBACK);
        assertFalse(TrueUuidBridge.isStrongPremium(id), "OFFLINE_FALLBACK is NOT strong premium");
        TrueuuidApi.setStatus(AccountStatus.UNKNOWN);
        assertFalse(TrueUuidBridge.isStrongPremium(id), "UNKNOWN is NOT strong premium");
        assertFalse(TrueUuidBridge.isStrongPremium((UUID) null));
        assertFalse(TrueUuidBridge.isStrongPremium((net.minecraft.entity.player.ServerPlayerEntity) null));
    }

}
