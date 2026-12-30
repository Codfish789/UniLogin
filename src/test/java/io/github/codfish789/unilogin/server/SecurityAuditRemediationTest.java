package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.audit.AuditLog;
import io.github.codfish789.unilogin.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.BCryptSha256;
import io.github.codfish789.unilogin.db.Records;
import io.github.codfish789.unilogin.db.Storage;
import io.github.codfish789.unilogin.protocol.Crypto;
import net.minecraft.command.ICommandSender;
import net.minecraft.network.rcon.RConConsoleSource;
import net.minecraft.util.ChatMessageComponent;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.World;
import org.junit.Test;

import java.io.File;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.RSAPublicKeySpec;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Unit tests covering Critical, High, Medium, and Low audit remediations on 1.6.4-Forge:
 * C-01 (trusted console senders), C-04 (custom payload channel allowlist),
 * H-09/H-10/M-06 (Storage MariaDB DDL, H2 credential unification + legacy fallback, orphan purge),
 * H-12 (null-safe isLocked for FakePlayer bracket names),
 * L-05 (Crypto e==65537 check, AuditLog serializeNulls + ALLOWED_EVENTS + secret scrubbing + close).
 */
public class SecurityAuditRemediationTest {

    public static final class McpIntegratedServer {
        boolean published;

        public boolean getPublic() {
            return published;
        }
    }

    public static final class SrgIntegratedServer {
        boolean published;

        public boolean func_71344_c() {
            return published;
        }
    }

    @Test
    public void h03SingleplayerAndPublishedLanUseCurrentMcpOrSrgState() {
        UniLoginConfig cfg = new UniLoginConfig();
        cfg.lan.authEnabled = true;
        cfg.lan.hostBypass = false;
        McpIntegratedServer mcp = new McpIntegratedServer();
        SrgIntegratedServer srg = new SrgIntegratedServer();
        assertTrue(UniLoginRuntime.isIntegratedLoginExempt(mcp, cfg, "Host", "Host"));
        assertTrue(UniLoginRuntime.isIntegratedLoginExempt(srg, cfg, "Host", "Host"));
        mcp.published = true;
        srg.published = true;
        assertFalse(UniLoginRuntime.isIntegratedLoginExempt(mcp, cfg, "Host", "Host"));
        assertFalse(UniLoginRuntime.isIntegratedLoginExempt(srg, cfg, "Host", "Guest"));
        cfg.lan.hostBypass = true;
        assertTrue(UniLoginRuntime.isIntegratedLoginExempt(srg, cfg, "Host", "host"));
        assertFalse(UniLoginRuntime.isIntegratedLoginExempt(mcp, cfg, "Host", "Guest"));
        assertFalse(UniLoginRuntime.isIntegratedLoginExempt(new Object(), cfg, "Host", "Guest"));
        cfg.lan.authEnabled = false;
        assertTrue(UniLoginRuntime.isIntegratedLoginExempt(mcp, cfg, "Host", "Guest"));
    }

    @Test
    public void m08ResolvesFloatingCounterInMcpSrgAndNotchNamespaces() throws Exception {
        class SrgHandler {
            private int field_72572_g = 35;
        }
        class NotchHandler {
            private int f = 42;
        }
        assertEquals("ticksForFloatKick", UniLoginRuntime.resolveFloatingTickField(
                net.minecraft.network.NetServerHandler.class).getName());
        SrgHandler handler = new SrgHandler();
        java.lang.reflect.Field counter = UniLoginRuntime.resolveFloatingTickField(SrgHandler.class);
        assertNotNull("SRG-only handler must support the floating reset", counter);
        counter.setInt(handler, 0);
        assertEquals(0, handler.field_72572_g);
        assertEquals(42, UniLoginRuntime.resolveFloatingTickField(NotchHandler.class).getInt(new NotchHandler()));
    }

    @Test
    public void c01TrustedConsoleSenderAllowlistRejectsCommandBlocksAndUnknownSenders() {
        assertFalse(UniLoginRuntime.isTrustedConsoleSender(null));
        ICommandSender fakeCmdBlock = new ICommandSender() {
            @Override public String getCommandSenderName() { return "@"; }
            @Override public void sendChatToPlayer(ChatMessageComponent chat) {}
            @Override public boolean canCommandSenderUseCommand(int i, String s) { return true; }
            @Override public ChunkCoordinates getPlayerCoordinates() { return new ChunkCoordinates(0, 0, 0); }
            @Override public World getEntityWorld() { return null; }
        };
        assertFalse("unknown / command-block sender must NOT be admin",
                UniLoginRuntime.isTrustedConsoleSender(fakeCmdBlock));
        assertTrue("RConConsoleSource must be trusted console sender",
                UniLoginRuntime.isTrustedConsoleSender(new RConConsoleSource()));
    }

    @Test
    public void c04CustomPayloadAllowlistBlocksDangerousChannelsWhileLocked() {
        assertTrue(GuardedNetServerHandler.isAllowedCustomPayloadChannel("unilogin"));
        assertTrue(GuardedNetServerHandler.isAllowedCustomPayloadChannel("FML"));
        assertTrue(GuardedNetServerHandler.isAllowedCustomPayloadChannel("FML|HS"));
        assertTrue(GuardedNetServerHandler.isAllowedCustomPayloadChannel("REGISTER"));
        assertTrue(GuardedNetServerHandler.isAllowedCustomPayloadChannel("UNREGISTER"));

        assertFalse(GuardedNetServerHandler.isAllowedCustomPayloadChannel(null));
        assertFalse(GuardedNetServerHandler.isAllowedCustomPayloadChannel(""));
        assertFalse(GuardedNetServerHandler.isAllowedCustomPayloadChannel("MC|BEdit"));
        assertFalse(GuardedNetServerHandler.isAllowedCustomPayloadChannel("MC|BSign"));
        assertFalse(GuardedNetServerHandler.isAllowedCustomPayloadChannel("MC|AdvCdm"));
        assertFalse(GuardedNetServerHandler.isAllowedCustomPayloadChannel("MC|Beacon"));
        assertFalse(GuardedNetServerHandler.isAllowedCustomPayloadChannel("MC|ItemName"));
        assertFalse(GuardedNetServerHandler.isAllowedCustomPayloadChannel("MC|TrSel"));
        assertFalse(GuardedNetServerHandler.isAllowedCustomPayloadChannel("BuildCraft"));
        assertFalse(GuardedNetServerHandler.isAllowedCustomPayloadChannel("unilogin:auth"));
    }

    @Test
    public void h09MariadbMapsToMysqlDdlAndPurgeDeletesOrphanPendingRestores() {
        assertEquals("assets/unilogin/sql/mysql.sql", Storage.ddlResourceFor(Storage.Type.MARIADB));
        assertEquals("assets/unilogin/sql/mysql.sql", Storage.ddlResourceFor(Storage.Type.MYSQL));
        assertNotNull("MariaDB DDL resource must resolve",
                Storage.class.getClassLoader().getResourceAsStream(Storage.ddlResourceFor(Storage.Type.MARIADB)));

        File dir = new File("build/test-db/audit-purge-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        UniLoginConfig cfg = new UniLoginConfig();
        Storage st = Storage.open(cfg, dir);
        try {
            long now = 100L * 86_400_000L;
            // Zero inactive accounts exist, ONLY a stale orphan pending_restore row.
            Records.PendingRestore pr = new Records.PendingRestore();
            pr.playerKey = "orphan-key";
            pr.accountId = null;
            pr.dimension = "0";
            pr.posX = 1.0;
            pr.posY = 64.0;
            pr.posZ = 1.0;
            pr.createdAt = 1_000L;
            pr.updatedAt = 1_000L;
            assertTrue(st.insertPendingRestore(pr));
            assertNotNull(st.findPendingRestore("orphan-key"));

            Records.PurgeResult res = st.purge(30, Collections.<String>emptySet(), now);
            assertEquals(0, res.accountsDeleted);
            assertEquals("orphan stale pending_restore must be deleted even when 0 accounts deleted",
                    1, res.restoresDeleted);
            assertNull(st.findPendingRestore("orphan-key"));
        } finally {
            st.close();
        }
    }

    @Test
    public void m06H2UsesSaByDefaultAndFallsBackToLegacyEmptyCredentials() throws Exception {
        // Fresh H2 database opens with "sa" / "" and read pool works cleanly.
        File dirFresh = new File("build/test-db/audit-h2-fresh-" + System.nanoTime());
        assertTrue(dirFresh.mkdirs());
        UniLoginConfig cfgFresh = new UniLoginConfig();
        cfgFresh.storage.type = "H2";
        Storage fresh = Storage.open(cfgFresh, dirFresh);
        try {
            assertEquals(Storage.Type.H2, fresh.getType());
            assertFalse(fresh.isRegistered("nobody"));
        } finally {
            fresh.close();
        }

        // Legacy H2 database created with empty user/password ("", "") must still open via 28000 fallback.
        File dirLegacy = new File("build/test-db/audit-h2-legacy-" + System.nanoTime());
        assertTrue(dirLegacy.mkdirs());
        UniLoginConfig cfgLegacy = new UniLoginConfig();
        cfgLegacy.storage.type = "H2";
        File h2File = new File(dirLegacy, cfgLegacy.storage.h2.file).getAbsoluteFile();
        assertTrue(h2File.getParentFile().mkdirs() || h2File.getParentFile().isDirectory());
        Class.forName("org.h2.Driver");
        Connection legacyConn = DriverManager.getConnection("jdbc:h2:file:" + h2File.getPath().replace('\\', '/'), "", "");
        legacyConn.close();

        Storage legacy = Storage.open(cfgLegacy, dirLegacy);
        try {
            assertEquals(Storage.Type.H2, legacy.getType());
            assertFalse(legacy.isRegistered("nobody"));
        } finally {
            legacy.close();
        }
    }

    @Test
    public void h12NullSafeIsLockedDoesNotNpeOnFakePlayerBracketNames() throws Exception {
        File dir = new File("build/test-db/audit-rt-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        UniLoginRuntime rt = UniLoginRuntime.start(dir);
        try {
            assertFalse(rt.isLocked(null));
            assertFalse(rt.isLocked(""));
            assertFalse(rt.isLocked("[BuildCraft]"));
            assertFalse(rt.isLocked("[Forestry]"));
            assertFalse(rt.isAuthenticated("[BuildCraft]"));
        } finally {
            UniLoginRuntime.stop();
        }
    }

    @Test
    public void l05CryptoEnforcesStandardExponent65537() throws Exception {
        KeyPair kp = Crypto.generateRsaKeyPair();
        byte[] goodDer = Crypto.publicKeyDer(kp.getPublic());
        assertNotNull(Crypto.parseRsaPublicKey(goodDer));

        // Craft an RSA public key with exponent e=3 (non-65537) and verify rejection.
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        java.security.interfaces.RSAPublicKey base = (java.security.interfaces.RSAPublicKey) kpg.generateKeyPair().getPublic();
        byte[] badExpDer = KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(base.getModulus(), BigInteger.valueOf(3)))
                .getEncoded();
        try {
            Crypto.parseRsaPublicKey(badExpDer);
            fail("RSA key with exponent 3 must be rejected");
        } catch (GeneralSecurityException expected) {
            // expected
        }
    }

    @Test
    public void l05AuditLogSerializesNullsEnforcesAllowedEventsScrubsSecretsAndClosesCleanly() throws Exception {
        File dir = new File("build/test-db/audit-log-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        AuditLog log = new AuditLog(dir, new AuditLog.Settings(true, "logs/audit.log", "NONE", 10, 5));
        Map<String, Object> detail = new HashMap<String, Object>();
        detail.put("password", "SuperSecret123!");
        detail.put("note", "$unilogin$bcrypt-sha256$12$abcdef");
        detail.put("safeKey", "ok");
        log.log(new AuditLog.Event("UNKNOWN_BOGUS_EVENT", "INFO", "SYSTEM", null, null, "noop",
                null, null, "SUCCESS", null, null));
        log.log(new AuditLog.Event("ADMIN_CMD", "INFO", "CONSOLE", null, null, "info",
                "Steve", null, "SUCCESS", null, detail));
        log.close();

        File out = new File(dir, "logs/audit.log");
        assertTrue(out.isFile());
        String content = new String(Files.readAllBytes(out.toPath()), StandardCharsets.UTF_8);
        String[] lines = content.trim().split("\\r?\\n");
        assertEquals("disallowed event must be ignored; exactly 1 record expected", 1, lines.length);
        assertTrue("null fields must be serialized explicitly", lines[0].contains("\"actorUuid\":null"));
        assertTrue("null reason must be serialized explicitly", lines[0].contains("\"reason\":null"));
        assertFalse("plaintext password must be scrubbed", lines[0].contains("SuperSecret123!"));
        assertFalse("bcrypt hash must be scrubbed", lines[0].contains("$unilogin$bcrypt-sha256$"));
        assertTrue("safe metadata must remain intact", lines[0].contains("\"safeKey\":\"ok\""));
    }

    @Test
    public void h13BcryptReflectiveAdapterRoundTrips() {
        String h = BCryptSha256.hash("AuditPass_2026".toCharArray(), 10);
        assertTrue(BCryptSha256.verify("AuditPass_2026".toCharArray(), h).isMatch());
        assertFalse(BCryptSha256.verify("WrongPass_2026".toCharArray(), h).isMatch());
    }
}
