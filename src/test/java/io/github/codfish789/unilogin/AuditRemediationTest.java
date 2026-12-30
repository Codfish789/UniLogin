package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.client.ClientConfig;
import io.github.codfish789.unilogin.core.ApiBridge;
import io.github.codfish789.unilogin.core.AuditLog;
import io.github.codfish789.unilogin.core.AuthLogic;
import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.ConfigLoader;
import io.github.codfish789.unilogin.core.I18n;
import io.github.codfish789.unilogin.core.PasswordLogFilter;
import io.github.codfish789.unilogin.core.PendingMigrations;
import io.github.codfish789.unilogin.core.SecurityPolicies;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.crypto.CryptoUtil;
import io.github.codfish789.unilogin.crypto.PasswordHasher;
import io.github.codfish789.unilogin.protocol.Messages;
import io.github.codfish789.unilogin.protocol.Protocol;
import io.github.codfish789.unilogin.storage.Account;
import io.github.codfish789.unilogin.storage.AccountDao;
import io.github.codfish789.unilogin.storage.Storage;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.message.SimpleMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive unit/regression tests for the audit remediation checklist on 1.21.11-NeoForge
 * (C-01, C-10, C-12, H-01, H-03, H-04, H-05, H-06, M-03, M-04, M-05, M-06, M-08, M-10, L-01, L-05).
 */
class AuditRemediationTest {

    private static String readSrc(String rel) throws Exception {
        return Files.readString(Path.of(rel), StandardCharsets.UTF_8);
    }

    private static String extractMethod(String src, String sig) {
        int start = src.indexOf(sig);
        assertTrue(start >= 0, "missing method: " + sig);
        int brace = src.indexOf('{', start);
        int depth = 0;
        for (int i = brace; i < src.length(); i++) {
            if (src.charAt(i) == '{') depth++;
            else if (src.charAt(i) == '}') {
                depth--;
                if (depth == 0) return src.substring(start, i + 1);
            }
        }
        throw new AssertionError("unclosed method: " + sig);
    }

    @Test
    void c01AdminPrivilegeEscalationAndActorSpoofingFixed() throws Exception {
        assertTrue(SecurityPolicies.canExecuteAdmin(true, true, true, false, true));
        assertFalse(SecurityPolicies.canExecuteAdmin(true, false, true, false, true));
        assertFalse(SecurityPolicies.canExecuteAdmin(true, true, true, false, false));
        assertTrue(SecurityPolicies.canExecuteAdmin(false, false, false, true, true));
        assertFalse(SecurityPolicies.canExecuteAdmin(false, false, false, true, false));
        assertFalse(SecurityPolicies.canExecuteAdmin(false, false, false, false, true));
        assertFalse(SecurityPolicies.canExecuteAdmin(false, false, true, true, true));
        assertEquals("Steve", SecurityPolicies.resolveActorName("Steve", "Steve", false, false));
        assertEquals("CONSOLE", SecurityPolicies.resolveActorName(null, "Server", true, false));
        assertEquals("Rcon", SecurityPolicies.resolveActorName(null, "Rcon", false, true));
        assertEquals("@", SecurityPolicies.resolveActorName(null, "@", false, false));

        String src = readSrc("src/main/java/io/github/codfish789/unilogin/core/UniLoginCommands.java");
        assertFalse(src.contains("private static boolean commandBlock("));
        assertFalse(src.contains("if (p == null) {\n            return true;\n        }"));
        assertFalse(src.contains(".redirect("));
        assertTrue(src.contains("RconConsoleSource"));
        assertTrue(src.contains("Permission.HasCommandLevel"));
    }

    @Test
    void c10PreVoidJoinDormancyAndAutoAuthResyncWired() throws Exception {
        String src = readSrc("src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");
        String place = extractMethod(src, "public boolean onPlaceNewPlayer(ServerPlayer player)");
        int exemptIdx = place.indexOf("isExemptLogin(server, profile)");
        int addIdx = place.indexOf("preVoidJoin.add(uuid)");
        assertTrue(exemptIdx > 0 && addIdx > exemptIdx, "C-10: onPlaceNewPlayer must check dormancy/exempt before preVoidJoin.add");
        assertTrue(place.contains("isFakePlayer(player)"));

        String resync = extractMethod(src, "private void resyncWorldAfterPreVoidBypass(ServerPlayer player)");
        assertTrue(resync.contains("connection.teleport("));
        assertTrue(resync.contains("ClientboundInitializeBorderPacket"));
        assertTrue(resync.contains("sendLevelInfo("));
        assertTrue(resync.contains("chunkSender.sendNextChunks("));

        String fin = extractMethod(src, "private void finalizeAuthenticated(");
        assertTrue(fin.contains("preVoidJoin.remove(s.uuid)"));
        assertTrue(fin.contains("resyncWorldAfterPreVoidBypass("));

        String nonSub = extractMethod(src, "public boolean completeNonSubmitSuccess(");
        assertTrue(nonSub.contains("finalizeAuthenticated("));

        String join = extractMethod(src, "private void handleJoin(ServerPlayer player)");
        assertTrue(join.contains("preVoidJoin.remove(uuid)"));
        assertTrue(join.contains("resyncWorldAfterPreVoidBypass("));
    }

    @Test
    void c12BlockResyncEnforcesReachLoadedChunkAndServerThread() throws Exception {
        assertTrue(SecurityPolicies.withinBlockResyncReach(0.5, 64.5, 0.5, 0, 64, 0));
        assertTrue(SecurityPolicies.withinBlockResyncReach(0.5, 64.5, 0.5, 16, 64, 0));
        assertFalse(SecurityPolicies.withinBlockResyncReach(0.5, 64.5, 0.5, 17, 64, 0));
        assertFalse(SecurityPolicies.withinBlockResyncReach(0.0, 64.0, 0.0, 1_000_000, 64, 1_000_000));
        assertFalse(SecurityPolicies.withinBlockResyncReach(Double.NaN, 64.0, 0.0, 0, 64, 0));

        String filter = readSrc("src/main/java/io/github/codfish789/unilogin/core/isolation/LockedPacketFilter.java");
        assertTrue(filter.contains("srv.isSameThread()"));
        assertTrue(filter.contains("level.hasChunkAt(pos)"));
        assertTrue(filter.contains("level.isInWorldBounds(pos)"));
        assertTrue(filter.contains("withinBlockResyncReach("));

        String prot = readSrc("src/main/java/io/github/codfish789/unilogin/core/Protection.java");
        assertTrue(prot.contains("LockedPacketFilter.resyncBlock("));

        String gameMixin = readSrc("src/main/java/io/github/codfish789/unilogin/mixin/server/ServerGamePacketListenerImplMixin.java");
        for (String sig : new String[]{
                "unilogin$denyPlayerAction(", "unilogin$denyUseItemOn(",
                "unilogin$denyContainerClick(", "unilogin$denyCreativeSlot("}) {
            assertTrue(extractMethod(gameMixin, sig).contains("unilogin$onServerThread()"),
                    "C-12: " + sig + " must guard against Netty-thread execution");
        }
    }

    @Test
    void h01AndH06SignedChatAndBundleUnrollingWired() throws Exception {
        String filter = readSrc("src/main/java/io/github/codfish789/unilogin/core/isolation/LockedPacketFilter.java");
        assertTrue(filter.contains("custom.payload() instanceof net.neoforged.neoforge.network.payload.AuxiliaryLightDataPayload"),
                "pre-void chunk filtering must also remove the bundled light payload");
        assertTrue(filter.contains("filterOutboundDepth("));
        assertTrue(filter.contains("MAX_BUNDLE_DEPTH"));
        String dropMethod = extractMethod(filter, "public static boolean isLockedInfoDrop(Packet<?> packet)");
        assertFalse(dropMethod.contains("ClientboundPlayerChatPacket"));

        String gameMixin = readSrc("src/main/java/io/github/codfish789/unilogin/mixin/server/ServerGamePacketListenerImplMixin.java");
        assertTrue(gameMixin.contains("method = \"sendPlayerChatMessage\""));
        assertTrue(gameMixin.contains("method = \"performSignedChatCommand\""));
        assertFalse(gameMixin.contains("\"handleChatSessionUpdate\""));

        String commonMixin = readSrc("src/main/java/io/github/codfish789/unilogin/mixin/server/ServerCommonPacketListenerImplMixin.java");
        assertTrue(commonMixin.contains("self.send(filtered, listener)"));
    }

    @Test
    void h03LanAuthAndSingleplayerExemptionWorkProperly() throws Exception {
        assertTrue(SecurityPolicies.isLoginExempt(true, true, false, false, false, true, false));
        assertFalse(SecurityPolicies.isLoginExempt(true, true, true, false, false, true, false));
        assertFalse(SecurityPolicies.isLoginExempt(true, false, false, false, false, true, false));
        assertTrue(SecurityPolicies.isLoginExempt(false, true, false, false, true, false, true));
        assertFalse(SecurityPolicies.isLoginExempt(false, true, false, true, true, true, false));
        assertTrue(SecurityPolicies.isLoginExempt(false, true, false, true, true, true, true));
        assertFalse(SecurityPolicies.isLoginExempt(false, true, false, true, true, false, true));
        assertTrue(SecurityPolicies.isLoginExempt(false, true, false, true, false, false, false));

        String src = readSrc("src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");
        String lanMethod = extractMethod(src, "private boolean isLanPublished()");
        assertFalse(lanMethod.contains("isSingleplayer()"));
        assertTrue(lanMethod.contains("s.isPublished()"));
    }

    @Test
    void h04DirectIpFeaturesAndH05NonIpFailClosed() {
        Config cfg = ConfigLoader.defaults();
        for (String mode : new String[]{"BUNGEE", "VELOCITY"}) {
            cfg.proxyMode = mode;
            AuthLogic.Arrival unverified = new AuthLogic.Arrival();
            SecurityPolicies.populateArrivalIp(unverified, "203.0.113.42", cfg, false);
            assertFalse(unverified.ipConfirmed);
            assertFalse(unverified.ipSessionAllowed);
            assertFalse(unverified.ipBanAllowed);
            assertFalse(unverified.ipRegLimitAllowed);
        }
        cfg.proxyMode = "NONE";
        AuthLogic.Arrival direct = new AuthLogic.Arrival();
        SecurityPolicies.populateArrivalIp(direct, "203.0.113.42", cfg, false);
        assertTrue(direct.ipConfirmed);
        assertTrue(direct.ipSessionAllowed);
        assertTrue(direct.ipBanAllowed);
        assertTrue(direct.ipRegLimitAllowed);

        AuthLogic.Arrival proxied = new AuthLogic.Arrival();
        SecurityPolicies.populateArrivalIp(proxied, "203.0.113.42", cfg, true);
        assertFalse(proxied.ipSessionAllowed);
        assertFalse(proxied.ipBanAllowed);
        assertFalse(proxied.ipRegLimitAllowed);

        for (String bad : new String[]{"local", "<unknown>", "unknown", "", null, "not-an-ip", "127.0.0.1", "::1"}) {
            AuthLogic.Arrival a = new AuthLogic.Arrival();
            SecurityPolicies.populateArrivalIp(a, bad, cfg, false);
            assertFalse(a.ipConfirmed, "H-05 fail-closed for " + bad);
            assertFalse(a.ipSessionAllowed);
            assertFalse(a.ipBanAllowed);
        }
    }

    @Test
    void m03ClientLoginOnlyChecksNonEmptyAndMaxUtf8Bytes() {
        assertNull(ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_LOGIN, "Alice", "a", "", 12, 32, "^[A-Za-z0-9]+$"));
        assertNull(ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_LOGIN, "Alice", "pass word \u4e2d", "", 12, 32, "^[A-Za-z0-9]+$"));
        assertEquals("unilogin.gui.error.emptyPassword", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_LOGIN, "Alice", "", "", 6, 64, "^[A-Za-z0-9]+$"));
        assertEquals("unilogin.error.password_too_long", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_LOGIN, "Alice", "a".repeat(129), "", 6, 64, "^[A-Za-z0-9]+$"));
        assertEquals("unilogin.error.password_too_short", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_REGISTER, "Alice", "Ab1!", "Ab1!", 6, 64, "^[A-Za-z0-9!]+$"));
        assertNull(ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_REGISTER, "Alice", "Abcdef1!", "Abcdef1!", 6, 64, "^[A-Za-z0-9!]+$"));
    }

    @Test
    void m04ClientConfigCapsSizeAndDetectsLifecycleChats(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config/unilogin/client.json");
        Files.createDirectories(file.getParent());
        String huge = "{\"configVersion\":1,\"rememberedServer\":\"s\",\"rememberedUsername\":\"u\","
                + "\"rememberedPassword\":\"v1:uUakU45SmSCkgF+1+A==\",\"pad\":\"" + "A".repeat(70_000) + "\"}";
        Files.writeString(file, huge, StandardCharsets.UTF_8);
        ClientConfig.load(dir);
        assertNull(ClientConfig.rememberedPasswordFor("s", "u"));

        I18n i18n = new I18n(dir, ConfigLoader.defaults());
        assertTrue(ClientViewPolicy.isCredentialInvalidatingChat(
                "[UniLogin] Password changed. All previous sessions have been revoked.", i18n));
        assertTrue(ClientViewPolicy.isCredentialInvalidatingChat(
                "[UniLogin] Your account has been deleted. You may register again to continue.", i18n));
        assertTrue(ClientViewPolicy.isCredentialInvalidatingChat("[UniLogin] Logged out.", i18n));
        assertFalse(ClientViewPolicy.isCredentialInvalidatingChat("[UniLogin] Login successful. Welcome back!", i18n));

        String boot = readSrc("src/main/java/io/github/codfish789/unilogin/client/ClientBootstrap.java");
        assertTrue(boot.contains("FMLPaths.GAMEDIR.get()"));
        assertTrue(boot.contains("suppressRememberAutofill"));
    }

    @Test
    void m05AndM06StorageTimeoutsCheckpointOrderAndH2Fallback(@TempDir Path dir) throws Exception {
        Config cfg = ConfigLoader.defaults();
        Properties pg = Storage.remoteConnectionProperties(Storage.Type.POSTGRESQL, cfg);
        assertEquals("5", pg.getProperty("connectTimeout"));
        assertEquals("15", pg.getProperty("socketTimeout"));
        Properties mysql = Storage.remoteConnectionProperties(Storage.Type.MYSQL, cfg);
        assertEquals("5000", mysql.getProperty("connectTimeout"));
        assertEquals("15000", mysql.getProperty("socketTimeout"));

        String storageSrc = readSrc("src/main/java/io/github/codfish789/unilogin/storage/Storage.java");
        int closeIdx = storageSrc.indexOf("public void close()");
        int poolCloseIdx = storageSrc.indexOf("readPool.closeAll()", closeIdx);
        int checkpointIdx = storageSrc.indexOf("PRAGMA wal_checkpoint(TRUNCATE)", closeIdx);
        assertTrue(closeIdx > 0 && poolCloseIdx > closeIdx && checkpointIdx > poolCloseIdx);
        assertTrue(storageSrc.contains("c.isValid(1)"));

        Path legacyDb = dir.resolve("config/unilogin/legacy-h2").toAbsolutePath();
        Files.createDirectories(legacyDb.getParent());
        Class.forName("org.h2.Driver");
        try (Connection c = DriverManager.getConnection("jdbc:h2:file:" + legacyDb + ";DB_CLOSE_ON_EXIT=FALSE", "", "")) {
            assertFalse(c.isClosed());
        }
        Config h2Cfg = ConfigLoader.defaults();
        h2Cfg.storageType = "H2";
        h2Cfg.h2File = "config/unilogin/legacy-h2";
        Storage h2 = new Storage(dir, h2Cfg);
        try {
            assertTrue(h2.init());
        } finally {
            h2.close();
        }
    }

    @Test
    void m08PasswordLogFilterAndFakePlayerExemption() throws Exception {
        Config cfg = ConfigLoader.defaults();
        cfg.aliasLogin = "l";
        cfg.aliasUnilogin = "ul";
        assertEquals("Steve issued server command: /login [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /login Secret1!", cfg));
        assertEquals("Steve issued server command: /l [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /l Secret1!", cfg));
        assertEquals("Steve issued server command: /ul register Bob [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /ul register Bob Secret1!", cfg));
        assertNull(PasswordLogFilter.redactIfSensitive("Steve issued server command: /say hi", cfg));

        PasswordLogFilter filter = new PasswordLogFilter(() -> cfg);
        Log4jLogEvent sensitive = Log4jLogEvent.newBuilder()
                .setLoggerName("net.minecraft.server.MinecraftServer")
                .setLevel(Level.INFO)
                .setMessage(new SimpleMessage("Steve issued server command: /login Secret99"))
                .build();
        assertEquals(Filter.Result.DENY, filter.filter(sensitive));

        String authSrc = readSrc("src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");
        assertTrue(authSrc.contains("FakePlayer"));
        assertTrue(authSrc.contains("PasswordLogFilter.install("));
        assertTrue(authSrc.contains("PasswordLogFilter.uninstall()"));
    }

    @Test
    void m10RequireAllRenamedPremiumPasswordSetup(@TempDir Path dir) {
        Config cfg = ConfigLoader.defaults();
        cfg.sqliteFile = "config/unilogin/m10.db";
        cfg.bcryptCost = 10;
        cfg.premiumPolicy = "REQUIRE_ALL";
        Storage storage = new Storage(dir, cfg);
        assertTrue(storage.init());
        try {
            UUID premiumUuid = UUID.nameUUIDFromBytes("premium-uuid:OldName".getBytes(StandardCharsets.UTF_8));
            Account acc = new Account();
            acc.usernameLower = "oldname";
            acc.usernameCanonical = "OldName";
            acc.uuid = premiumUuid.toString();
            acc.offlineUuid = ApiBridge.offlineUuid("OldName").toString();
            acc.authSource = "PREMIUM_VERIFIED";
            acc.passwordHash = null;
            acc.registerIp = "203.0.113.10";
            acc.registerTime = System.currentTimeMillis();
            acc.updatedAt = acc.registerTime;
            long id = storage.write(c -> AccountDao.insert(c, cfg.tablePrefix, acc));

            AuthLogic.Arrival arrival = new AuthLogic.Arrival();
            arrival.username = "NewName";
            arrival.usernameLower = "newname";
            arrival.offlineUuid = ApiBridge.offlineUuid("NewName").toString();
            arrival.incomingUuid = premiumUuid;
            arrival.playerKey = premiumUuid.toString();
            arrival.offlineArrival = false;
            arrival.strongPremium = true;
            arrival.effectiveIp = "203.0.113.10";
            arrival.ipConfirmed = true;
            arrival.ipBanAllowed = true;
            arrival.ipRegLimitAllowed = true;
            arrival.now = System.currentTimeMillis();

            PendingMigrations pending = new PendingMigrations();
            AuthLogic.ArrivalPlan plan = AuthLogic.resolve(storage, cfg, arrival, pending);
            assertEquals(AuthLogic.ArrivalPlan.Kind.FIRST_SET_PASSWORD, plan.kind);
            assertTrue(plan.rename);

            Messages.AuthPlaintext pt = new Messages.AuthPlaintext();
            pt.username = "NewName";
            pt.password = "Abcdef1!";
            pt.passwordBytes = pt.password.getBytes(StandardCharsets.UTF_8);
            pt.action = Protocol.ACTION_REGISTER;

            AuthLogic.SubmitResult res = AuthLogic.processSubmit(
                    storage, cfg, pending, arrival,
                    (u, n, src, m, r) -> true, pt, Protocol.ACTION_REGISTER, 3, 0L, System.currentTimeMillis());
            assertEquals(AuthLogic.SubmitResult.Kind.SUCCESS_PASSWORD, res.kind);
            assertEquals(AuthSource.PREMIUM_VERIFIED, res.source);

            Account updated = storage.read(c -> AccountDao.findById(c, cfg.tablePrefix, id, false));
            assertEquals("NewName", updated.usernameCanonical);
            assertEquals("newname", updated.usernameLower);
            assertTrue(PasswordHasher.verify("Abcdef1!", updated.passwordHash));
        } finally {
            storage.close();
        }
    }

    @Test
    void l01AuditLogStemAndL05RsaExponent(@TempDir Path dir) throws Exception {
        Config c = ConfigLoader.defaults();
        c.auditEnabled = true;
        c.auditPath = "logs/custom-auth.jsonl";
        c.auditRotation = "SIZE";
        c.auditMaxFileSizeMb = 1;
        c.auditMaxBackupFiles = 2;
        AuditLog log = new AuditLog(dir, c);
        String big = "y".repeat(120_000);
        for (int i = 0; i < 24; i++) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("i", i);
            d.put("pad", big);
            log.record("ADMIN_CMD", "INFO", "CONSOLE", null, null, "info", "p" + i, null, "SUCCESS", null, d);
        }
        log.close();
        try (Stream<Path> s = Files.list(dir.resolve("logs"))) {
            java.util.List<String> names = s.map(p -> p.getFileName().toString()).toList();
            long custom = names.stream().filter(n -> n.matches("custom-auth-\\d{8}-\\d{6}(-\\d+)?\\.jsonl")).count();
            long hardcoded = names.stream().filter(n -> n.startsWith("unilogin-audit-")).count();
            assertTrue(custom >= 1 && custom <= 2);
            assertEquals(0, hardcoded);
        }

        KeyPair kp = CryptoUtil.generateRsaKeyPair();
        RSAPublicKey valid = (RSAPublicKey) kp.getPublic();
        BigInteger spoofedExp = BigInteger.valueOf(65537L).add(BigInteger.ONE.shiftLeft(32));
        RSAPublicKey spoofed = (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(valid.getModulus(), spoofedExp));
        assertThrows(CryptoUtil.CryptoException.class, () -> CryptoUtil.parseRsaPublicKey(spoofed.getEncoded()));
    }

    @Test
    void lockPreservesVitalsAndHonorsProtectionOptions() throws Exception {
        String code = readSrc("src/main/java/io/github/codfish789/unilogin/core/Protection.java");
        assertTrue(code.contains("a.food = p.getFoodData().getFoodLevel()"));
        assertTrue(code.contains("p.getFoodData().setFoodLevel(a.food)"));
        assertTrue(code.contains("p.getFoodData().setSaturation(a.saturation)"));
        assertTrue(code.contains("p.setAirSupply(a.air)"));
        assertTrue(code.contains("p.setRemainingFireTicks(a.fireTicks)"));
        assertTrue(code.contains("p.getHealth() > a.health"));
        assertFalse(code.contains("p.setHealth(p.getMaxHealth())"));
        assertFalse(code.contains("p.setInvulnerable(true)"));
        assertTrue(code.contains("auth.config().damageImmunity && auth.isLocked("));
        assertTrue(code.contains("mobTargetImmunity"));
        assertTrue(code.contains("cfg.oxygenLock"));
        assertTrue(code.contains("cfg.hungerLock"));
        assertTrue(code.contains("cfg.blindnessEnabled"));
    }

    @Test
    void rememberedPasswordIsClearedForCredentialCommandsOnly() {
        for (String command : new String[]{"logout", "/unregister", "ChangePassword old new", "cp old new"}) {
            assertTrue(ClientViewPolicy.invalidatesRememberedPassword(command), command);
        }
        assertFalse(ClientViewPolicy.invalidatesRememberedPassword("login secret"));
        assertFalse(ClientViewPolicy.invalidatesRememberedPassword("msg user logout"));
        assertFalse(ClientViewPolicy.invalidatesRememberedPassword("logoutAll"));
        assertFalse(ClientViewPolicy.invalidatesRememberedPassword(null));
    }

    @Test
    void logoutLocksImmediatelyAndDelayedIpSessionsAreRevalidated() throws Exception {
        String manager = readSrc("src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");
        int start = manager.indexOf("public void commandLogout(");
        int lock = manager.indexOf("relockAfterLogout(", start);
        assertTrue(start >= 0 && lock > start && lock < manager.indexOf("submitAuth(", start));
        assertTrue(manager.contains("cur.sessionEpoch != plan.account.sessionEpoch"));
        assertTrue(manager.contains("ipRevocations.blocks(cur.id, cur.sessionEpoch, now)"));
        for (String callback : new String[]{"applyAutoIpResult", "applyAutoResult"}) {
            int from = manager.indexOf("private void " + callback + "(");
            String body = manager.substring(from, manager.indexOf("\n    }", from));
            assertFalse(body.contains("storage.read("));
            assertTrue(body.contains("fallback.account = fallbackAccount"));
        }
    }

    @Test
    void inventoryRestoreSavesTheConnectedPlayerThroughTheDeclaringClass() throws Exception {
        String code = readSrc("src/main/java/io/github/codfish789/unilogin/core/Protection.java");
        assertTrue(code.contains("PlayerList.class.getDeclaredMethod(\"save\", ServerPlayer.class)"));
        assertFalse(code.contains("getPlayerList().getClass().getDeclaredMethod("));
        assertTrue(code.contains("players.getPlayer(p.getUUID()) != p"));
        assertTrue(code.contains("players.saveAll()"));
    }

    @Test
    void forcedLoginCannotBypassRestoreOrReportSuccessAfterFailure() throws Exception {
        String auth = readSrc("src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");
        int start = auth.indexOf("public boolean completeNonSubmitSuccess(");
        assertTrue(start >= 0);
        String forced = auth.substring(start, auth.indexOf("\n    }", start));
        assertTrue(forced.contains("finalizeAuthenticated(s, account, method,"));
        assertTrue(forced.contains("s.state != State.AUTHENTICATED"));
        assertFalse(forced.contains("s.state = State.AUTHENTICATED"));
        String cmd = readSrc("src/main/java/io/github/codfish789/unilogin/core/UniLoginCommands.java");
        int check = cmd.indexOf("if (!a.completeNonSubmitSuccess(");
        int failure = cmd.indexOf("ERR_RESTORE_FAILED", check);
        int success = cmd.indexOf("unilogin.cmd.forcelogin.success", check);
        assertTrue(check >= 0 && failure > check && success > failure);
        assertTrue(cmd.substring(failure, success).contains("return;"));
    }

    @Test
    void existingRestoreWinsOverTemporaryVoidReturn() throws Exception {
        String source = readSrc("src/main/java/io/github/codfish789/unilogin/core/Protection.java");
        int start = source.indexOf("public boolean restoreBeforeAuthenticated(");
        int leave = source.indexOf("s.voidIsolated && !restoreFromVoid(s, p, true)", start);
        int move = source.indexOf("transfer(p, level, row.posX", start);
        int save = source.indexOf("forceSavePlayer(p)", start);
        int consume = source.indexOf("PendingRestoreDao.deleteIfUnchanged(", start);
        assertTrue(start >= 0 && leave > start && move > leave && save > move && consume > save);
        int placement = source.indexOf("private void applyPlacement(");
        assertTrue(placement > 0);
        String body = source.substring(placement, source.indexOf("\n    }", placement));
        assertTrue(body.contains("if (row.hasBackup())"));
        assertTrue(body.contains("!s.voidIsolated && cfg.safeSpawnEnabled"));
    }

    @org.junit.jupiter.api.Test
    void isolationTravelDoesNotBounceBackToTheLockedReturnAnchor() throws Exception {
        String code = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/io/github/codfish789/unilogin/core/Protection.java")), java.nio.charset.StandardCharsets.UTF_8);
        org.junit.jupiter.api.Assertions.assertTrue(code.contains("transfer(p, level, spot.x(), spot.y(), spot.z()"));
        org.junit.jupiter.api.Assertions.assertTrue(code.contains("!isOurTransfer(p, p.level().dimension())"));
        org.junit.jupiter.api.Assertions.assertTrue(code.contains("!isOurTransfer(p, event.getDimension())"));
        org.junit.jupiter.api.Assertions.assertTrue(code.contains("transfer.player() == player"));
        org.junit.jupiter.api.Assertions.assertTrue(code.contains("transfer.destination().dimension().equals(destination)"));
        org.junit.jupiter.api.Assertions.assertTrue(code.contains("currentTransfer.remove();"));
    }
}
