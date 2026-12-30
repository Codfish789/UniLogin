package io.github.codfish789.unilogin.server;

import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import io.github.codfish789.unilogin.audit.AuditLog;
import io.github.codfish789.unilogin.client.ClientRuntime;
import io.github.codfish789.unilogin.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.BCryptSha256;
import io.github.codfish789.unilogin.core.client.ClientConfigFile;
import io.github.codfish789.unilogin.coremod.LoginGuardTransformer;
import io.github.codfish789.unilogin.db.Records;
import io.github.codfish789.unilogin.db.Storage;
import io.github.codfish789.unilogin.protocol.Crypto;
import io.github.codfish789.unilogin.protocol.Frames;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.command.ICommandSender;
import net.minecraft.network.play.client.C00PacketKeepAlive;
import net.minecraft.network.play.client.C01PacketChatMessage;
import net.minecraft.network.play.client.C14PacketTabComplete;
import net.minecraft.network.play.client.C16PacketClientStatus;
import net.minecraft.network.play.client.C17PacketCustomPayload;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.network.play.server.S38PacketPlayerListItem;
import net.minecraft.network.play.server.S3DPacketDisplayScoreboard;
import net.minecraft.network.rcon.RConConsoleSource;
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.util.CheckClassAdapter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Comprehensive unit tests for all Critical/High/Medium/Low audit remediations on 1.7.10-Forge (GTNH):
 * C-01, C-04, C-06, C-07 (coremod ASM + OutboundGuard), H-09/H-10/M-06, H-11 (post-auth chat),
 * M-04 (ClientConfigFile 64 KiB cap), M-09 (NetworkChannel max bytes), L-05 (Crypto + AuditLog).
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
    public void h03OnlyDedicatedOnlineAuthenticationForcesPremiumVerification() {
        assertFalse(UniLoginRuntime.forceOnlineMode(false, true, true));
        assertFalse(UniLoginRuntime.forceOnlineMode(true, false, true));
        assertFalse(UniLoginRuntime.forceOnlineMode(true, true, false));
        assertTrue(UniLoginRuntime.forceOnlineMode(true, true, true));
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
    public void c01TrustedConsoleSenderRejectsCommandBlocksAndUnknownSenders() {
        assertFalse(UniLoginRuntime.isTrustedConsoleSender(null));
        ICommandSender cmdBlockLike = new ICommandSender() {
            @Override public String getCommandSenderName() { return "@"; }
            @Override public IChatComponent func_145748_c_() { return new ChatComponentText("@"); }
            @Override public void addChatMessage(IChatComponent c) {}
            @Override public boolean canCommandSenderUseCommand(int lvl, String cmd) { return true; }
            @Override public ChunkCoordinates getPlayerCoordinates() { return new ChunkCoordinates(0, 0, 0); }
            @Override public World getEntityWorld() { return null; }
        };
        assertFalse(UniLoginRuntime.isTrustedConsoleSender(cmdBlockLike));
        assertTrue(UniLoginRuntime.isTrustedConsoleSender(new RConConsoleSource()));
    }

    @Test
    public void c04AndH11InboundGuardStrictAllowlistAndPostAuthChatInterception() {
        assertTrue(InboundGuard.isAllowedWhileLocked(new C00PacketKeepAlive(1)));
        assertTrue(InboundGuard.isAllowedWhileLocked(new C17PacketCustomPayload("unilogin:auth", new byte[]{1})));
        assertTrue(InboundGuard.isAllowedWhileLocked(new C17PacketCustomPayload("FML|HS", new byte[]{1})));
        assertTrue(InboundGuard.isAllowedWhileLocked(new C17PacketCustomPayload("REGISTER", new byte[]{1})));
        assertTrue(InboundGuard.isAllowedWhileLocked(new FMLProxyPacket(Unpooled.wrappedBuffer(new byte[]{1}), "unilogin:auth")));

        // Denied while locked (C-04): arbitrary payloads, C16, C14, etc.
        assertFalse(InboundGuard.isAllowedWhileLocked(new C17PacketCustomPayload("MC|BEdit", new byte[]{1})));
        assertFalse(InboundGuard.isAllowedWhileLocked(new C17PacketCustomPayload("MC|AdvCdm", new byte[]{1})));
        assertFalse(InboundGuard.isAllowedWhileLocked(new C17PacketCustomPayload("AE2", new byte[]{1})));
        assertFalse(InboundGuard.isAllowedWhileLocked(new FMLProxyPacket(Unpooled.wrappedBuffer(new byte[]{1}), "Thaumcraft")));
        assertFalse(InboundGuard.isAllowedWhileLocked(new C16PacketClientStatus(C16PacketClientStatus.EnumState.PERFORM_RESPAWN)));
        assertFalse(InboundGuard.isAllowedWhileLocked(new C14PacketTabComplete("/op")));

        // H-11: post-auth C01PacketChatMessage must STILL reach onInboundChat for log redaction.
        UUID id = UUID.randomUUID();
        final List<String> intercepted = new ArrayList<String>();
        final List<Object> forwarded = new ArrayList<Object>();
        final GuardChannelRegistry reg = new GuardChannelRegistry();
        InboundGuard.Sink sink = new InboundGuard.Sink() {
            @Override public boolean isCurrentGuardChannel(UUID u, io.netty.channel.Channel c) { return reg.isCurrent(u, c); }
            @Override public void onGuardChannelInactive(UUID u, io.netty.channel.Channel c) { reg.onInactive(u, c); }
            @Override public void onClientLocale(UUID u, String lang) {}
            @Override public boolean isLocked(UUID u) { return false; } // AUTHENTICATED!
            @Override public boolean onInboundChat(UUID u, String text) {
                intercepted.add(text);
                return text.startsWith("/changepassword");
            }
            @Override public void runOnMain(Runnable task) { task.run(); }
            @Override public void resyncBlock(UUID u, int x, int y, int z) {}
        };
        EmbeddedChannel ch = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
        ch.pipeline().addBefore(ch.pipeline().names().get(0), "packet_handler", new ChannelInboundHandlerAdapter() {
            @Override public void channelRead(ChannelHandlerContext ctx, Object msg) { forwarded.add(msg); }
        });
        assertTrue(reg.install(id, ch, sink));

        ch.pipeline().fireChannelRead(new C01PacketChatMessage("/changepassword Old!1 New!2"));
        assertEquals(1, intercepted.size());
        assertTrue("post-auth /changepassword must NOT reach vanilla packet_handler", forwarded.isEmpty());

        ch.pipeline().fireChannelRead(new C01PacketChatMessage("hello world"));
        assertEquals(2, intercepted.size());
        assertEquals("normal post-auth chat must pass through", 1, forwarded.size());
        ch.close();
    }

    @Test
    public void c07CoremodTransformerProducesValidBytecodeOnServerConfigurationManager() throws Exception {
        String res = ServerConfigurationManager.class.getName().replace('.', '/') + ".class";
        InputStream in = ServerConfigurationManager.class.getClassLoader().getResourceAsStream(res);
        assertNotNull("ServerConfigurationManager class bytes must be on test classpath", in);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
        } finally {
            in.close();
        }
        byte[] orig = bos.toByteArray();
        LoginGuardTransformer transformer = new LoginGuardTransformer();
        byte[] transformed = transformer.transform(
                "net.minecraft.server.management.ServerConfigurationManager",
                "net.minecraft.server.management.ServerConfigurationManager",
                orig);
        assertNotNull(transformed);
        assertFalse("bytecode must be modified", java.util.Arrays.equals(orig, transformed));

        // Verify structural ASM bytecode validity (without Class.forName inside transformer).
        StringWriter sw = new StringWriter();
        CheckClassAdapter.verify(new ClassReader(transformed),
                ServerConfigurationManager.class.getClassLoader(), false, new PrintWriter(sw));
        assertEquals("ASM verification output must be empty: " + sw, "", sw.toString());
    }

    @Test
    public void c07OutboundGuardDropsSocialPacketsWhileLockedAndHonorsInstanceBypass() {
        UUID id = UUID.randomUUID();
        final Set<Object> bypass = new HashSet<Object>();
        OutboundGuard.Sink outSink = new OutboundGuard.Sink() {
            @Override public boolean isLocked(UUID u) { return true; }
            @Override public String sessionPlayerName(UUID u) { return "Alice"; }
            @Override public boolean consumeOutboundBypass(UUID u, Object packet) { return bypass.remove(packet); }
        };
        EmbeddedChannel ch = new EmbeddedChannel(new OutboundGuard(id, outSink));

        // Other player chat, Tab, scoreboard are dropped while locked.
        ch.writeOutbound(new S02PacketChat(new ChatComponentText("<Bob> hi")));
        assertNull("other chat must be dropped", ch.readOutbound());
        ch.writeOutbound(new S38PacketPlayerListItem("Bob", true, 10));
        assertNull("other Tab entry must be dropped", ch.readOutbound());
        ch.writeOutbound(new S3DPacketDisplayScoreboard(1, null));
        assertNull("scoreboard display must be dropped", ch.readOutbound());

        // Self Tab entry passes.
        S38PacketPlayerListItem selfTab = new S38PacketPlayerListItem("Alice", true, 5);
        ch.writeOutbound(selfTab);
        assertEquals(selfTab, ch.readOutbound());

        // Instance-keyed bypassed own chat passes once.
        S02PacketChat ownChat = new S02PacketChat(new ChatComponentText("[UniLogin] Please log in"));
        bypass.add(ownChat);
        ch.writeOutbound(ownChat);
        assertEquals(ownChat, ch.readOutbound());
        ch.close();
    }

    @Test
    public void h09AndM06StorageMariadbDdlH2FallbackAndOrphanPurge() throws Exception {
        assertEquals("assets/unilogin/sql/mysql.sql", Storage.ddlResourceFor(Storage.Type.MARIADB));
        assertNotNull(Storage.class.getClassLoader().getResourceAsStream(Storage.ddlResourceFor(Storage.Type.MARIADB)));

        File dir = new File("build/test-db/audit1710-purge-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        UniLoginConfig cfg = new UniLoginConfig();
        Storage st = Storage.open(cfg, dir);
        try {
            long now = 100L * 86_400_000L;
            Records.PendingRestore pr = new Records.PendingRestore();
            pr.playerKey = "orphan-1710";
            pr.accountId = null;
            pr.dimension = "0";
            pr.posX = 0; pr.posY = 64; pr.posZ = 0;
            pr.createdAt = 1_000L; pr.updatedAt = 1_000L;
            assertTrue(st.insertPendingRestore(pr));
            Records.PurgeResult res = st.purge(30, Collections.<String>emptySet(), now);
            assertEquals(0, res.accountsDeleted);
            assertEquals(1, res.restoresDeleted);
            assertNull(st.findPendingRestore("orphan-1710"));
        } finally {
            st.close();
        }

        // Legacy H2 empty credentials fallback on SQLState 28000
        File dirLegacy = new File("build/test-db/audit1710-h2-legacy-" + System.nanoTime());
        assertTrue(dirLegacy.mkdirs());
        UniLoginConfig cfgH2 = new UniLoginConfig();
        cfgH2.storage.type = "H2";
        File h2File = new File(dirLegacy, cfgH2.storage.h2.file).getAbsoluteFile();
        assertTrue(h2File.getParentFile().mkdirs() || h2File.getParentFile().isDirectory());
        Class.forName("org.h2.Driver");
        Connection legacyConn = DriverManager.getConnection("jdbc:h2:file:" + h2File.getPath().replace('\\', '/'), "", "");
        legacyConn.close();
        Storage legacy = Storage.open(cfgH2, dirLegacy);
        try {
            assertEquals(Storage.Type.H2, legacy.getType());
            assertFalse(legacy.isRegistered("nobody"));
        } finally {
            legacy.close();
        }
    }

    @Test
    public void m04ClientConfigFileEnforces64KiBCapAndM09NetworkChannelBoundsPayload() throws Exception {
        File dir = new File("build/test-db/audit1710-cfg-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        File big = new File(dir, "big.json");
        byte[] oversized = new byte[ClientConfigFile.MAX_CONFIG_BYTES + 16];
        java.util.Arrays.fill(oversized, (byte) ' ');
        Files.write(big.toPath(), oversized);
        try {
            ClientConfigFile.readPrivate(big.toPath());
            fail("readPrivate must reject files larger than 64 KiB");
        } catch (IOException expected) {
            // expected
        }

        FMLProxyPacket tooBig = new FMLProxyPacket(
                Unpooled.wrappedBuffer(new byte[Frames.MAX_INBOUND_BYTES + 1]), NetworkChannel.NAME);
        assertNull("NetworkChannel.copyPayload must reject payloads > MAX_INBOUND_BYTES",
                NetworkChannel.copyPayload(tooBig));
        FMLProxyPacket okPkt = new FMLProxyPacket(
                Unpooled.wrappedBuffer(new byte[]{1, 2, 3}), NetworkChannel.NAME);
        assertEquals(3, NetworkChannel.copyPayload(okPkt).length);
    }

    @Test
    public void l05CryptoExponentAndAuditLogNullsAllowedEventsScrubbing() throws Exception {
        KeyPair kp = Crypto.generateRsaKeyPair();
        assertNotNull(Crypto.parseRsaPublicKey(Crypto.publicKeyDer(kp.getPublic())));
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        java.security.interfaces.RSAPublicKey base = (java.security.interfaces.RSAPublicKey) kpg.generateKeyPair().getPublic();
        byte[] badExpDer = KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(base.getModulus(), BigInteger.valueOf(3)))
                .getEncoded();
        try {
            Crypto.parseRsaPublicKey(badExpDer);
            fail("non-65537 exponent must fail");
        } catch (GeneralSecurityException expected) {
            // expected
        }

        File dir = new File("build/test-db/audit1710-log-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        AuditLog log = new AuditLog(dir, new AuditLog.Settings(true, "logs/audit.log", "NONE", 10, 5));
        Map<String, Object> detail = new HashMap<String, Object>();
        detail.put("password", "Secret!99");
        detail.put("hash", "$unilogin$bcrypt-sha256$12$xxxx");
        detail.put("ok", "yes");
        log.log(new AuditLog.Event("NOT_ALLOWED_EVENT", "INFO", "SYSTEM", null, null, "x", null, null, "SUCCESS", null, null));
        log.log(new AuditLog.Event("ADMIN_CMD", "INFO", "CONSOLE", null, null, "info", "Steve", null, "SUCCESS", null, detail));
        log.close();

        String content = new String(Files.readAllBytes(new File(dir, "logs/audit.log").toPath()), StandardCharsets.UTF_8);
        String[] lines = content.trim().split("\\r?\\n");
        assertEquals(1, lines.length);
        assertTrue(lines[0].contains("\"actorUuid\":null"));
        assertFalse(lines[0].contains("Secret!99"));
        assertFalse(lines[0].contains("$unilogin$"));
        assertTrue(lines[0].contains("\"ok\":\"yes\""));

        assertTrue(BCryptSha256.verify("Test1710!".toCharArray(), BCryptSha256.hash("Test1710!".toCharArray(), 10)).isMatch());
    }
}
