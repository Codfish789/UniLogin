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
 * Comprehensive unit/regression tests for the security & reliability audit remediation checklist
 * (C-01, C-08, C-12, H-01, H-03, H-04, H-05, H-06, M-03, M-04, M-05, M-06, M-08, M-10, L-01, L-05).
 */
class AuditRemediationTest {

    private static String readSrc(String rel) throws Exception {
        return Files.readString(Path.of(rel), StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ C-01

    @Test
    void c01AdminPrivilegeEscalationAndActorSpoofingFixed() throws Exception {
        // Players must be BOTH authenticated AND have required op level.
        assertTrue(SecurityPolicies.canExecuteAdmin(true, true, true, false, true));
        assertFalse(SecurityPolicies.canExecuteAdmin(true, false, true, false, true), "unauthenticated op must be denied");
        assertFalse(SecurityPolicies.canExecuteAdmin(true, true, true, false, false), "authenticated non-op must be denied");

        // Non-player senders: ONLY genuine console/RCON with permission allowed; command blocks/entities/functions denied.
        assertTrue(SecurityPolicies.canExecuteAdmin(false, false, false, true, true), "console/RCON with permission allowed");
        assertFalse(SecurityPolicies.canExecuteAdmin(false, false, false, true, false), "console/RCON without permission denied");
        assertFalse(SecurityPolicies.canExecuteAdmin(false, false, false, false, true), "command block / datapack function denied even with permission");
        assertFalse(SecurityPolicies.canExecuteAdmin(false, false, true, true, true), "non-player entity sender denied");

        // Actor names must not spoof CONSOLE for non-MinecraftServer sources.
        assertEquals("Steve", SecurityPolicies.resolveActorName("Steve", "Steve", false, false));
        assertEquals("CONSOLE", SecurityPolicies.resolveActorName(null, "Server", true, false));
        assertEquals("Rcon", SecurityPolicies.resolveActorName(null, "Rcon", false, true));
        assertEquals("RCON", SecurityPolicies.resolveActorName(null, "", false, true));
        assertEquals("@", SecurityPolicies.resolveActorName(null, "@", false, false));
        assertEquals("UNKNOWN", SecurityPolicies.resolveActorName(null, null, false, false));

        String src = readSrc("src/main/java/io/github/codfish789/unilogin/core/UniLoginCommands.java");
        assertFalse(src.contains("private static boolean commandBlock("), "broken commandBlock string check must be removed");
        assertFalse(src.contains("if (p == null) { return true; }"), "non-player fail-open must be removed");
        assertTrue(src.contains("RconConsoleSource"), "must explicitly verify MinecraftServer / RconConsoleSource");
    }

    // ------------------------------------------------------------------ C-08

    @Test
    void c08AuthScreenNeverPassesNullToSetFormatter() throws Exception {
        String src = readSrc("src/main/java/io/github/codfish789/unilogin/client/AuthScreen.java");
        assertFalse(src.contains("setFormatter(this.passwordRevealed ? null"), "must not pass null formatter for passwordBox");
        assertFalse(src.contains("setFormatter(this.confirmRevealed ? null"), "must not pass null formatter for confirmBox");
        assertTrue(src.contains("FormattedCharSequence.forward(str, Style.EMPTY)"), "revealed formatter must return non-null FormattedCharSequence");
    }

    // ------------------------------------------------------------------ C-12

    @Test
    void c12BlockResyncEnforcesReachLoadedChunkAndServerThread() throws Exception {
        // Within 16 blocks (center at bx+0.5, by+0.5, bz+0.5)
        assertTrue(SecurityPolicies.withinBlockResyncReach(0.5, 64.5, 0.5, 0, 64, 0));
        assertTrue(SecurityPolicies.withinBlockResyncReach(0.5, 64.5, 0.5, 16, 64, 0), "exact 16-block boundary allowed");
        assertFalse(SecurityPolicies.withinBlockResyncReach(0.5, 64.5, 0.5, 17, 64, 0), "17 blocks rejected");
        assertFalse(SecurityPolicies.withinBlockResyncReach(0.0, 64.0, 0.0, 1_000_000, 64, 1_000_000), "far coordinates rejected");
        assertFalse(SecurityPolicies.withinBlockResyncReach(Double.NaN, 64.0, 0.0, 0, 64, 0));

        String src = readSrc("src/main/java/io/github/codfish789/unilogin/core/BlockResync.java");
        assertTrue(src.contains("srv.isSameThread()"), "must dispatch off-thread calls to server thread");
        assertTrue(src.contains("level.hasChunkAt(pos)"), "must check hasChunkAt before querying block state");
        assertTrue(src.contains("level.isInWorldBounds(pos)"), "must check world bounds");
        assertTrue(src.contains("withinReach("), "must enforce <= 16 block reach");
    }

    // ------------------------------------------------------------------ H-01 & H-06

    @Test
    void h01AndH06SignedChatAndBundleUnrollingWired() throws Exception {
        String filter = readSrc("src/main/java/io/github/codfish789/unilogin/core/isolation/LockedPacketFilter.java");
        assertTrue(filter.contains("ClientboundBundlePacket"), "H-06: recursive ClientboundBundlePacket unrolling present");
        assertTrue(filter.contains("MAX_BUNDLE_DEPTH"), "H-06: recursion depth cap present");
        int infoIdx = filter.indexOf("LOCKED_INFO_DROP");
        int infoEnd = filter.indexOf(";", infoIdx);
        assertFalse(filter.substring(infoIdx, infoEnd).contains("ClientboundPlayerChatPacket"),
                "H-01: ClientboundPlayerChatPacket must not be dropped post-mutation in LOCKED_INFO_DROP");

        String mixin = readSrc("src/main/java/io/github/codfish789/unilogin/mixin/ServerGamePacketListenerImplMixin.java");
        assertTrue(mixin.contains("send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V"),
                "H-06: must hook 2-arg send overload");
        assertTrue(mixin.contains("method = \"sendPlayerChatMessage\""), "H-01: must intercept sendPlayerChatMessage at HEAD");
        assertTrue(mixin.contains("method = \"performChatCommand\""), "H-01: must intercept performChatCommand at Commands.performCommand INVOKE");
        assertFalse(mixin.contains("handleChatAck"), "H-01: must not drop ServerboundChatAckPacket");
        assertFalse(mixin.contains("handleChatSessionUpdate"), "H-01: must not drop ServerboundChatSessionUpdatePacket");
    }

    // ------------------------------------------------------------------ H-03

    @Test
    void h03LanAuthAndSingleplayerExemptionWorkProperly() throws Exception {
        // Dedicated server
        assertTrue(SecurityPolicies.isLoginExempt(true, true, false, false, false, true, false), "dedicated online-mode dormant");
        assertFalse(SecurityPolicies.isLoginExempt(true, true, true, false, false, true, false), "dedicated online-mode enabled");
        assertFalse(SecurityPolicies.isLoginExempt(true, false, false, false, false, true, false), "dedicated offline-mode active");

        // Integrated singleplayer (not published to LAN) -> always exempt
        assertTrue(SecurityPolicies.isLoginExempt(false, true, false, false, true, false, true));
        assertTrue(SecurityPolicies.isLoginExempt(false, false, false, false, true, false, true));

        // Integrated LAN published with lanAuthEnabled=true (even when IntegratedServer reports onlineMode=true!)
        assertFalse(SecurityPolicies.isLoginExempt(false, true, false, true, true, true, false),
                "H-03: remote LAN player must be locked when lan.authEnabled=true");
        assertTrue(SecurityPolicies.isLoginExempt(false, true, false, true, true, true, true),
                "LAN host bypassed when lan.hostBypass=true");
        assertFalse(SecurityPolicies.isLoginExempt(false, true, false, true, true, false, true),
                "LAN host locked when lan.hostBypass=false");
        assertTrue(SecurityPolicies.isLoginExempt(false, true, false, true, false, false, false),
                "LAN exempt when lan.authEnabled=false");

        String src = readSrc("src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");
        int lanIdx = src.indexOf("private boolean isLanPublished()");
        int brace = src.indexOf('{', lanIdx);
        int depth = 0;
        int lanEnd = brace;
        for (int i = brace; i < src.length(); i++) {
            if (src.charAt(i) == '{') depth++;
            else if (src.charAt(i) == '}') { depth--; if (depth == 0) { lanEnd = i + 1; break; } }
        }
        String lanMethod = src.substring(lanIdx, lanEnd);
        assertFalse(lanMethod.contains("isSingleplayer()"), "H-03: isLanPublished must not reject isSingleplayer()==true");
        assertTrue(lanMethod.contains("s.isPublished()"), "H-03: must call s.isPublished() directly");
    }

    // ------------------------------------------------------------------ H-04 & H-05

    @Test
    void h04DirectIpFeaturesAndH05NonIpFailClosed() {
        Config cfg = ConfigLoader.defaults();
        // Default proxy flags are false; direct connections MUST still allow IP features when ipConfirmed.
        assertFalse(cfg.allowIpSession);
        assertFalse(cfg.allowIpBan);
        assertFalse(cfg.allowIpRegistrationLimit);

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
        assertEquals("203.0.113.42", direct.effectiveIp);
        assertTrue(direct.ipConfirmed);
        assertTrue(direct.ipSessionAllowed, "H-04: direct connection IP session must not be gated by proxy.allowIpSession");
        assertTrue(direct.ipBanAllowed, "H-04: direct connection IP ban must not be gated by proxy.allowIpBan");
        assertTrue(direct.ipRegLimitAllowed, "H-04: direct connection IP reg limit must not be gated by proxy.allowIpRegistrationLimit");

        // Trusted proxy path strictly respects proxy.allowIp* flags.
        AuthLogic.Arrival proxiedDefault = new AuthLogic.Arrival();
        SecurityPolicies.populateArrivalIp(proxiedDefault, "203.0.113.42", cfg, true);
        assertTrue(proxiedDefault.ipConfirmed);
        assertFalse(proxiedDefault.ipSessionAllowed);
        assertFalse(proxiedDefault.ipBanAllowed);
        assertFalse(proxiedDefault.ipRegLimitAllowed);

        cfg.allowIpSession = true;
        cfg.allowIpBan = true;
        AuthLogic.Arrival proxiedAllowed = new AuthLogic.Arrival();
        SecurityPolicies.populateArrivalIp(proxiedAllowed, "203.0.113.42", cfg, true);
        assertTrue(proxiedAllowed.ipSessionAllowed);
        assertTrue(proxiedAllowed.ipBanAllowed);
        assertFalse(proxiedAllowed.ipRegLimitAllowed);

        // H-05: non-IP addresses and loopback must fail closed.
        for (String bad : new String[]{"local", "<unknown>", "unknown", "", null, "not-an-ip", "127.0.0.1", "::1"}) {
            AuthLogic.Arrival a = new AuthLogic.Arrival();
            SecurityPolicies.populateArrivalIp(a, bad, cfg, false);
            assertFalse(a.ipConfirmed, "H-05: must fail closed for " + bad);
            assertFalse(a.ipSessionAllowed, "H-05: ipSessionAllowed must be false for " + bad);
            assertFalse(a.ipBanAllowed, "H-05: ipBanAllowed must be false for " + bad);
            assertFalse(a.ipRegLimitAllowed, "H-05: ipRegLimitAllowed must be false for " + bad);
        }
    }

    // ------------------------------------------------------------------ M-03

    @Test
    void m03ClientLoginOnlyChecksNonEmptyAndMaxUtf8Bytes() {
        // Legacy password failing stricter register policy (short, space, non-ASCII, equals username) MUST pass on FORM_LOGIN.
        assertNull(ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_LOGIN, "Alice", "a", "", 12, 32, "^[A-Za-z0-9]+$"));
        assertNull(ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_LOGIN, "Alice", "Alice", "", 12, 32, "^[A-Za-z0-9]+$"));
        assertNull(ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_LOGIN, "Alice", "pass word \u4e2d", "", 12, 32, "^[A-Za-z0-9]+$"));

        // Empty and > 128 UTF-8 bytes fail on FORM_LOGIN.
        assertEquals("unilogin.gui.error.emptyPassword", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_LOGIN, "Alice", "", "", 6, 64, "^[A-Za-z0-9]+$"));
        assertEquals("unilogin.error.password_too_long", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_LOGIN, "Alice", "a".repeat(129), "", 6, 64, "^[A-Za-z0-9]+$"));
        assertEquals("unilogin.error.password_too_long", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_LOGIN, "Alice", "\u4e2d".repeat(43), "", 6, 64, "^[A-Za-z0-9]+$"), "43*3=129 UTF-8 bytes");

        // FORM_REGISTER enforces all policy rules.
        assertEquals("unilogin.gui.error.emptyConfirm", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_REGISTER, "Alice", "Abcdef1!", "", 6, 64, "^[A-Za-z0-9!]+$"));
        assertEquals("unilogin.gui.error.confirmMismatch", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_REGISTER, "Alice", "Abcdef1!", "Other1!", 6, 64, "^[A-Za-z0-9!]+$"));
        assertEquals("unilogin.error.password_too_short", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_REGISTER, "Alice", "Ab1!", "Ab1!", 6, 64, "^[A-Za-z0-9!]+$"));
        assertEquals("unilogin.error.password_too_long", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_REGISTER, "Alice", "A".repeat(65), "A".repeat(65), 6, 64, "^[A-Za-z0-9!]+$"));
        assertEquals("unilogin.error.password_charset", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_REGISTER, "Alice", "Abc 123", "Abc 123", 6, 64, "^[A-Za-z0-9!]+$"));
        assertEquals("unilogin.error.password_equals_username", ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_REGISTER, "Alice123", "alice123", "alice123", 6, 64, "^[A-Za-z0-9!]+$"));
        assertNull(ClientViewPolicy.validateClientSubmit(
                Protocol.FORM_REGISTER, "Alice", "Abcdef1!", "Abcdef1!", 6, 64, "^[A-Za-z0-9!]+$"));
    }

    // ------------------------------------------------------------------ M-04

    @Test
    void m04ClientConfigCapsSizeRejectsSymlinksAndDetectsLifecycleChats(@TempDir Path dir) throws Exception {
        // Oversized client.json (> 64 KiB) is rejected on load (defaults retained, no remembered record loaded).
        Path file = dir.resolve("config/unilogin/client.json");
        Files.createDirectories(file.getParent());
        String huge = "{\"configVersion\":1,\"rememberedServer\":\"s\",\"rememberedUsername\":\"u\","
                + "\"rememberedPassword\":\"v1:uUakU45SmSCkgF+1+A==\",\"pad\":\"" + "A".repeat(70_000) + "\"}";
        Files.writeString(file, huge, StandardCharsets.UTF_8);
        ClientConfig.load(dir);
        assertNull(ClientConfig.rememberedPasswordFor("s", "u"), "M-04: files > 64 KiB must be rejected");

        // Chat invalidation detection across locales
        I18n i18n = new I18n(dir, ConfigLoader.defaults());
        assertTrue(ClientViewPolicy.isCredentialInvalidatingChat(
                "[UniLogin] Password changed. All previous sessions have been revoked.", i18n));
        assertTrue(ClientViewPolicy.isCredentialInvalidatingChat(
                "[UniLogin] Your account has been deleted. You may register again to continue.", i18n));
        assertTrue(ClientViewPolicy.isCredentialInvalidatingChat("[UniLogin] Logged out.", i18n));
        assertTrue(ClientViewPolicy.isCredentialInvalidatingChat("[UniLogin] Logged out.  [Window login]", i18n));
        assertTrue(ClientViewPolicy.isCredentialInvalidatingChat(
                "[UniLogin] \u5bc6\u7801\u4fee\u6539\u6210\u529f\uff0c\u5176\u4ed6\u4f1a\u8bdd\u5df2\u5931\u6548\u3002", i18n));
        assertFalse(ClientViewPolicy.isCredentialInvalidatingChat("[UniLogin] Login successful. Welcome back!", i18n));
        assertFalse(ClientViewPolicy.isCredentialInvalidatingChat("Hello world", i18n));

        String boot = readSrc("src/main/java/io/github/codfish789/unilogin/client/ClientBootstrap.java");
        assertTrue(boot.contains("FMLPaths.GAMEDIR.get()"), "M-04: must use FMLPaths.GAMEDIR");
        assertTrue(boot.contains("suppressRememberAutofill"), "M-04: must suppress autofill after lifecycle events");
    }

    // ------------------------------------------------------------------ M-05 & M-06

    @Test
    void m05AndM06StorageTimeoutsCheckpointOrderAndH2Fallback(@TempDir Path dir) throws Exception {
        Config cfg = ConfigLoader.defaults();
        cfg.jdbcUsername = "u";
        cfg.jdbcPassword = "p";
        Properties pg = Storage.remoteConnectionProperties(Storage.Type.POSTGRESQL, cfg);
        assertEquals("5", pg.getProperty("connectTimeout"), "M-05: PostgreSQL connectTimeout is in seconds");
        assertEquals("15", pg.getProperty("socketTimeout"), "M-05: PostgreSQL socketTimeout is in seconds");

        Properties mysql = Storage.remoteConnectionProperties(Storage.Type.MYSQL, cfg);
        assertEquals("5000", mysql.getProperty("connectTimeout"), "MySQL connectTimeout is in ms");
        assertEquals("15000", mysql.getProperty("socketTimeout"), "MySQL socketTimeout is in ms");

        Properties maria = Storage.remoteConnectionProperties(Storage.Type.MARIADB, cfg);
        assertEquals("5000", maria.getProperty("connectTimeout"));
        assertEquals("15000", maria.getProperty("socketTimeout"));

        String storageSrc = readSrc("src/main/java/io/github/codfish789/unilogin/storage/Storage.java");
        int closeIdx = storageSrc.indexOf("public void close()");
        int poolCloseIdx = storageSrc.indexOf("readPool.closeAll()", closeIdx);
        int checkpointIdx = storageSrc.indexOf("PRAGMA wal_checkpoint(TRUNCATE)", closeIdx);
        assertTrue(closeIdx > 0 && poolCloseIdx > closeIdx && checkpointIdx > poolCloseIdx,
                "M-05: readPool must close BEFORE wal_checkpoint(TRUNCATE)");
        assertTrue(storageSrc.contains("c.isValid(1)"), "M-05: remote connections validated with isValid(1)");

        // M-06: H2 legacy DB created with empty ""/"" credentials still opens via 28000 fallback.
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
            assertTrue(h2.init(), "M-06: H2 must fall back to empty credentials on SQLState 28000");
        } finally {
            h2.close();
        }
    }

    // ------------------------------------------------------------------ M-08

    @Test
    void m08PasswordLogFilterRedactsCommandsAndAliases() throws Exception {
        Config cfg = ConfigLoader.defaults();
        cfg.aliasLogin = "l";
        cfg.aliasRegister = "reg";
        cfg.aliasChangepassword = "cp";
        cfg.aliasUnregister = "unreg";
        cfg.aliasUnilogin = "ul";

        assertEquals("Steve issued server command: /login [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /login SuperSecret123!", cfg));
        assertEquals("Steve issued server command: /register [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /register Secret1! Secret1!", cfg));
        assertEquals("Steve issued server command: /changepassword [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /changepassword Old1! New2@", cfg));
        assertEquals("Steve issued server command: /unregister [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /unregister Old1!", cfg));
        assertEquals("Steve issued server command: /unilogin register Bob [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /unilogin register Bob Pass123!", cfg));
        assertEquals("Steve issued server command: /unilogin changepassword Bob [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /unilogin changepassword Bob Pass123!", cfg));
        assertEquals("Steve issued server command: /l [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /l MyPass!", cfg));
        assertEquals("Steve issued server command: /reg [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /reg P1! P1!", cfg));
        assertEquals("Steve issued server command: /cp [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /cp Old1! New2!", cfg));
        assertEquals("Steve issued server command: /unreg [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /unreg Old1!", cfg));
        assertEquals("Steve issued server command: /ul register Bob [REDACTED]",
                PasswordLogFilter.redactIfSensitive("Steve issued server command: /ul register Bob Pass1!", cfg));

        // Non-sensitive commands remain untouched (returns null)
        assertNull(PasswordLogFilter.redactIfSensitive("Steve issued server command: /say hello world", cfg));
        assertNull(PasswordLogFilter.redactIfSensitive("Steve issued server command: /unilogin info Bob", cfg));
        assertNull(PasswordLogFilter.redactIfSensitive("Steve issued server command: /login", cfg));

        // Log4j2 filter returns DENY for sensitive event and NEUTRAL for benign event.
        PasswordLogFilter filter = new PasswordLogFilter(() -> cfg);
        Log4jLogEvent sensitive = Log4jLogEvent.newBuilder()
                .setLoggerName("net.minecraft.server.MinecraftServer")
                .setLevel(Level.INFO)
                .setMessage(new SimpleMessage("Steve issued server command: /login TopSecret99"))
                .build();
        assertEquals(Filter.Result.DENY, filter.filter(sensitive));
        Log4jLogEvent benign = Log4jLogEvent.newBuilder()
                .setLoggerName("net.minecraft.server.MinecraftServer")
                .setLevel(Level.INFO)
                .setMessage(new SimpleMessage("Steve joined the game"))
                .build();
        assertEquals(Filter.Result.NEUTRAL, filter.filter(benign));

        String authSrc = readSrc("src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");
        assertTrue(authSrc.contains("FakePlayer"), "M-08: AuthManager must exempt FakePlayer");
        assertTrue(authSrc.contains("PasswordLogFilter.install("), "M-08: PasswordLogFilter installed on server start");
        assertTrue(authSrc.contains("PasswordLogFilter.uninstall()"), "M-08: PasswordLogFilter uninstalled on server stop");
    }

    // ------------------------------------------------------------------ M-10

    @Test
    void m10RequireAllRenamedPremiumPasswordSetupAndNoAliasRedirect(@TempDir Path dir) throws Exception {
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

            // Renamed premium user arrives under REQUIRE_ALL with passwordHash == null.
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
            assertEquals(AuthLogic.SubmitResult.Kind.SUCCESS_PASSWORD, res.kind,
                    "M-10: renamed premium account with NULL password must succeed initial setup under REQUIRE_ALL");
            assertEquals(Protocol.OK, res.code);
            assertEquals(AuthSource.PREMIUM_VERIFIED, res.source);

            Account updated = storage.read(c -> AccountDao.findById(c, cfg.tablePrefix, id, false));
            assertEquals("NewName", updated.usernameCanonical);
            assertEquals("newname", updated.usernameLower);
            assertEquals(arrival.offlineUuid, updated.offlineUuid);
            assertEquals("PREMIUM_VERIFIED", updated.authSource);
            assertTrue(PasswordHasher.verify("Abcdef1!", updated.passwordHash));
        } finally {
            storage.close();
        }

        // M-10: UniLoginCommands must use explicit literal alias nodes, never .redirect(rootNode).
        String cmdSrc = readSrc("src/main/java/io/github/codfish789/unilogin/core/UniLoginCommands.java");
        assertFalse(cmdSrc.contains(".redirect("), "M-10: must not use Brigadier .redirect() for aliases");
        assertTrue(cmdSrc.contains("d.getRoot().getChild(alias) != null"), "M-10: must guard against clobbering existing commands");
    }

    // ------------------------------------------------------------------ L-01 & L-05

    @Test
    void l01AuditLogDerivesStemFromConfiguredPath(@TempDir Path dir) throws Exception {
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
        Path logs = dir.resolve("logs");
        long customBackups;
        long hardcodedBackups;
        try (Stream<Path> s = Files.list(logs)) {
            java.util.List<String> names = s.map(p -> p.getFileName().toString()).toList();
            customBackups = names.stream().filter(n -> n.matches("custom-auth-\\d{8}-\\d{6}(-\\d+)?\\.jsonl")).count();
            hardcodedBackups = names.stream().filter(n -> n.startsWith("unilogin-audit-")).count();
        }
        assertTrue(customBackups >= 1 && customBackups <= 2, "L-01: rotated & pruned with custom stem, found " + customBackups);
        assertEquals(0, hardcodedBackups, "L-01: must not use hardcoded unilogin-audit- stem");
    }

    @Test
    void l05RsaExponentUsesExactBigIntegerEquality() throws Exception {
        KeyPair kp = CryptoUtil.generateRsaKeyPair();
        RSAPublicKey valid = (RSAPublicKey) kp.getPublic();
        // Construct a syntactically valid 2048-bit RSA public key whose exponent is 65537 + 2^32
        // (intValue() == 65537, so the old bug would have accepted it!).
        BigInteger spoofedExp = BigInteger.valueOf(65537L).add(BigInteger.ONE.shiftLeft(32));
        assertEquals(65537, spoofedExp.intValue(), "precondition: intValue() truncates to 65537");
        RSAPublicKey spoofed = (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(valid.getModulus(), spoofedExp));
        assertThrows(CryptoUtil.CryptoException.class, () -> CryptoUtil.parseRsaPublicKey(spoofed.getEncoded()),
                "L-05: must reject RSA public key with exponent != 65537 (even when low 32 bits == 65537)");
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
        assertTrue(code.contains("PlayerList.class.getDeclaredMethod(\"m_6765_\", ServerPlayer.class)"));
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
        int leave = source.indexOf("s.isolationVoidActive && !restoreFromVoid(s, p)", start);
        int move = source.indexOf("p.teleportTo(level, row.posX", start);
        int save = source.indexOf("forceSavePlayer(p)", start);
        int consume = source.indexOf("PendingRestoreDao.deleteIfUnchanged(", start);
        assertTrue(start >= 0 && leave > start && move > leave && save > move && consume > save);
        int placement = source.indexOf("private void applyPlacement(");
        assertTrue(placement > 0);
        String body = source.substring(placement, source.indexOf("\n    }", placement));
        assertTrue(body.contains("if (row.hasBackup())"));
        assertTrue(body.contains("!s.isolationVoidActive && cfg.safeSpawnEnabled"));
    }
}
