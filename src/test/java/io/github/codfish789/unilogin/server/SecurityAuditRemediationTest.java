package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.audit.AuditLog;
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
import net.minecraft.command.CommandResultStats;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CPacketChatMessage;
import net.minecraft.network.play.client.CPacketConfirmTeleport;
import net.minecraft.network.play.client.CPacketCustomPayload;
import net.minecraft.network.play.client.CPacketKeepAlive;
import net.minecraft.network.play.server.SPacketUpdateBossInfo;
import net.minecraft.network.rcon.RConConsoleSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.PlayerList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.BossInfo;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.internal.FMLProxyPacket;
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
import java.nio.file.Paths;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Security audit remediation tests for 1.10.2-Forge (incl. C-05 & M-12 bossbar bypass/clear). */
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
    public void c05RuntimeNeverMutatesCapabilitiesDisableDamage() throws Exception {
        String rt = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java")), StandardCharsets.UTF_8);
        assertFalse("C-05: capabilities.disableDamage must never be set to true",
                rt.contains("capabilities.disableDamage = true"));
        String sess = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/server/AuthSession.java")), StandardCharsets.UTF_8);
        assertFalse("C-05: disableDamageSet flag must be removed", sess.contains("disableDamageSet"));
    }

    @Test
    public void c01TrustedConsoleSenderRejectsCommandBlocksAndUnknownSenders() {
        assertFalse(UniLoginRuntime.isTrustedConsoleSender(null));
        ICommandSender cmdBlockLike = new ICommandSender() {
            @Override public String getName() { return "@"; }
            @Override public ITextComponent getDisplayName() { return new TextComponentString("@"); }
            @Override public void sendMessage(ITextComponent c) {}
            @Override public boolean canUseCommand(int lvl, String cmd) { return true; }
            @Override public BlockPos getPosition() { return BlockPos.ORIGIN; }
            @Override public Vec3d getPositionVector() { return Vec3d.ZERO; }
            @Override public World getEntityWorld() { return null; }
            @Override public Entity getCommandSenderEntity() { return null; }
            @Override public boolean sendCommandFeedback() { return false; }
            @Override public void setCommandStat(CommandResultStats.Type type, int amount) {}
            @Override public MinecraftServer getServer() { return null; }
        };
        assertFalse(UniLoginRuntime.isTrustedConsoleSender(cmdBlockLike));
        assertTrue(UniLoginRuntime.isTrustedConsoleSender(new RConConsoleSource(null)));
    }

    @Test
    public void c04H11M12InboundGuardConfirmTeleportCustomPayloadsAndPostAuthChat() {
        assertTrue(InboundGuard.isAllowedWhileLocked(new CPacketKeepAlive(1)));
        assertTrue(InboundGuard.isAllowedWhileLocked(new CPacketConfirmTeleport(1)));
        assertTrue(InboundGuard.isAllowedWhileLocked(new CPacketCustomPayload("unilogin:auth", new PacketBuffer(Unpooled.buffer()))));
        assertTrue(InboundGuard.isAllowedWhileLocked(new CPacketCustomPayload("FML|HS", new PacketBuffer(Unpooled.buffer()))));
        assertTrue(InboundGuard.isAllowedWhileLocked(new CPacketCustomPayload("REGISTER", new PacketBuffer(Unpooled.buffer()))));
        assertTrue(InboundGuard.isAllowedWhileLocked(new FMLProxyPacket(new PacketBuffer(Unpooled.wrappedBuffer(new byte[]{1})), "unilogin:auth")));

        assertFalse(InboundGuard.isAllowedWhileLocked(new CPacketCustomPayload("MC|BEdit", new PacketBuffer(Unpooled.buffer()))));
        assertFalse(InboundGuard.isAllowedWhileLocked(new CPacketCustomPayload("CustomMod", new PacketBuffer(Unpooled.buffer()))));
        assertFalse(InboundGuard.isAllowedWhileLocked(new FMLProxyPacket(new PacketBuffer(Unpooled.wrappedBuffer(new byte[]{1})), "CustomMod")));

        UUID id = UUID.randomUUID();
        final List<String> intercepted = new ArrayList<String>();
        final List<Object> forwarded = new ArrayList<Object>();
        final GuardChannelRegistry reg = new GuardChannelRegistry();
        InboundGuard.Sink sink = new InboundGuard.Sink() {
            @Override public boolean isCurrentGuardChannel(UUID u, io.netty.channel.Channel c) { return reg.isCurrent(u, c); }
            @Override public void onGuardChannelInactive(UUID u, io.netty.channel.Channel c) { reg.onInactive(u, c); }
            @Override public void onClientLocale(UUID u, String lang) {}
            @Override public boolean isLocked(UUID u) { return false; }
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

        ch.pipeline().fireChannelRead(new CPacketChatMessage("/changepassword Old!1 New!2"));
        assertEquals(1, intercepted.size());
        assertTrue(forwarded.isEmpty());

        ch.pipeline().fireChannelRead(new CPacketChatMessage("hello world"));
        assertEquals(2, intercepted.size());
        assertEquals(1, forwarded.size());
        ch.close();
    }

    @Test
    public void m12OutboundGuardBossBarBypassDoesNotEraseTrackedAndChannelInactiveClears() {
        UUID playerId = UUID.randomUUID();
        UUID barId = UUID.randomUUID();
        BossInfo info = new BossInfo(barId, new TextComponentString("Dragon"), BossInfo.Color.PURPLE, BossInfo.Overlay.PROGRESS) {};
        OutboundGuard guard = new OutboundGuard(playerId, new OutboundGuard.Sink() {
            @Override public boolean isLocked(UUID uuid) { return true; }
        });
        EmbeddedChannel ch = new EmbeddedChannel(guard);
        // 1. Server sends ADD while locked -> dropped from wire, tracked in BOSS_BARS
        ch.writeOutbound(new SPacketUpdateBossInfo(SPacketUpdateBossInfo.Operation.ADD, info));
        assertNull(ch.readOutbound());
        assertEquals(1, OutboundGuard.trackedBossBarCount(playerId));

        // 2. Deliberate REMOVE inside meta bypass must NOT erase BOSS_BARS tracking!
        OutboundGuard.runWithMetaBypass(new Runnable() {
            @Override
            public void run() {
                ch.writeOutbound(new SPacketUpdateBossInfo(SPacketUpdateBossInfo.Operation.REMOVE, info));
            }
        });
        assertNotNull(ch.readOutbound());
        assertEquals("bypass REMOVE must keep tracked bar for auth restore", 1, OutboundGuard.trackedBossBarCount(playerId));

        // 3. Closing channel triggers channelInactive -> BOSS_BARS cleaned up (no memory leak)
        ch.close();
        assertEquals(0, OutboundGuard.trackedBossBarCount(playerId));
    }

    @Test
    public void m12CoremodTransformerProducesValidBytecodeWithoutComputeFrames() throws Exception {
        String res = PlayerList.class.getName().replace('.', '/') + ".class";
        InputStream in = PlayerList.class.getClassLoader().getResourceAsStream(res);
        assertNotNull("PlayerList class bytes must be on test classpath", in);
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
                "net.minecraft.server.management.PlayerList",
                "net.minecraft.server.management.PlayerList",
                orig);
        assertNotNull(transformed);
        assertFalse(java.util.Arrays.equals(orig, transformed));

        StringWriter sw = new StringWriter();
        CheckClassAdapter.verify(new ClassReader(transformed),
                PlayerList.class.getClassLoader(), false, new PrintWriter(sw));
        assertEquals("ASM verification output must be empty: " + sw, "", sw.toString());
    }

    @Test
    public void h09AndM06StorageMariadbDdlH2FallbackAndOrphanPurge() throws Exception {
        assertEquals("assets/unilogin/sql/mysql.sql", Storage.ddlResourceFor(Storage.Type.MARIADB));
        assertNotNull(Storage.class.getClassLoader().getResourceAsStream(Storage.ddlResourceFor(Storage.Type.MARIADB)));

        File dir = new File("build/test-db/audit1102-purge-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        UniLoginConfig cfg = new UniLoginConfig();
        Storage st = Storage.open(cfg, dir);
        try {
            long now = 100L * 86_400_000L;
            Records.PendingRestore pr = new Records.PendingRestore();
            pr.playerKey = "orphan-1102";
            pr.accountId = null;
            pr.dimension = "0";
            pr.posX = 0; pr.posY = 64; pr.posZ = 0;
            pr.createdAt = 1_000L; pr.updatedAt = 1_000L;
            assertTrue(st.insertPendingRestore(pr));
            Records.PurgeResult res = st.purge(30, Collections.<String>emptySet(), now);
            assertEquals(0, res.accountsDeleted);
            assertEquals(1, res.restoresDeleted);
            assertNull(st.findPendingRestore("orphan-1102"));
        } finally {
            st.close();
        }

        File dirLegacy = new File("build/test-db/audit1102-h2-legacy-" + System.nanoTime());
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
        File dir = new File("build/test-db/audit1102-cfg-" + System.nanoTime());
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
                new PacketBuffer(Unpooled.wrappedBuffer(new byte[Frames.MAX_INBOUND_BYTES + 1])), NetworkChannel.NAME);
        assertNull(NetworkChannel.copyPayload(tooBig, Frames.MAX_INBOUND_BYTES));
        FMLProxyPacket okPkt = new FMLProxyPacket(
                new PacketBuffer(Unpooled.wrappedBuffer(new byte[]{1, 2, 3})), NetworkChannel.NAME);
        assertEquals(3, NetworkChannel.copyPayload(okPkt, Frames.MAX_INBOUND_BYTES).length);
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

        File dir = new File("build/test-db/audit1102-log-" + System.nanoTime());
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

        assertTrue(BCryptSha256.verify("Test1102!".toCharArray(), BCryptSha256.hash("Test1102!".toCharArray(), 10)).isMatch());
    }
}
