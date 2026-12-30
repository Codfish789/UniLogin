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
import net.minecraft.network.rcon.RConConsoleSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.NetHandlerLoginServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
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

/** Security audit remediation tests for 1.12.2-Forge. */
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
    public void c04H11H12InboundGuardAllowlistPostAuthChatAndGuardRegistryReconnect() {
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
        final boolean[] locked = {false};
        final List<Runnable> queued = new ArrayList<Runnable>();
        InboundGuard.Sink sink = new InboundGuard.Sink() {
            @Override public boolean isCurrentGuardChannel(UUID u, io.netty.channel.Channel c) { return reg.isCurrent(u, c); }
            @Override public void onGuardChannelInactive(UUID u, io.netty.channel.Channel c) { reg.onInactive(u, c); }
            @Override public void onClientLocale(UUID u, String lang) {}
            @Override public boolean isInboundLocked(UUID u) { return locked[0]; }
            @Override public boolean onInboundChat(UUID u, String text) {
                intercepted.add(text);
                return text.startsWith("/changepassword");
            }
            @Override public void runOnMain(Runnable task) { queued.add(task); }
            @Override public void resyncBlockAndInventory(UUID u, BlockPos pos, boolean inv) {
                fail("late resync must not reach a replacement connection");
            }
        };
        EmbeddedChannel ch1 = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
        ch1.pipeline().addBefore(ch1.pipeline().names().get(0), "packet_handler", new ChannelInboundHandlerAdapter() {
            @Override public void channelRead(ChannelHandlerContext ctx, Object msg) { forwarded.add(msg); }
        });
        assertTrue(reg.install(id, ch1, sink));
        assertTrue(reg.isInstalled(id));

        // Post-auth sensitive command is intercepted and never forwarded.
        ch1.pipeline().fireChannelRead(new CPacketChatMessage("/changepassword Old!1 New!2"));
        assertEquals(1, intercepted.size());
        assertTrue(forwarded.isEmpty());

        // Normal post-auth chat passes through.
        ch1.pipeline().fireChannelRead(new CPacketChatMessage("hello world"));
        assertEquals(2, intercepted.size());
        assertEquals(1, forwarded.size());

        locked[0] = true;
        ch1.pipeline().fireChannelRead(new net.minecraft.network.play.client.CPacketCloseWindow(0));
        assertEquals(1, queued.size());

        // Same-UUID reconnect gets a fresh guard; closing stale ch1 does NOT detach ch2.
        EmbeddedChannel ch2 = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
        ch2.pipeline().addBefore(ch2.pipeline().names().get(0), "packet_handler", new ChannelInboundHandlerAdapter() {
            @Override public void channelRead(ChannelHandlerContext ctx, Object msg) { forwarded.add(msg); }
        });
        assertTrue(reg.install(id, ch2, sink));
        queued.get(0).run();
        assertFalse(reg.isCurrent(id, ch1));
        assertTrue(reg.isCurrent(id, ch2));

        // Stale ch1 packet is dropped silently and closing ch1 leaves ch2 active.
        ch1.pipeline().fireChannelRead(new CPacketChatMessage("stale"));
        assertEquals(2, intercepted.size());
        ch1.close();
        assertTrue(reg.isInstalled(id));
        assertTrue(reg.isCurrent(id, ch2));
        ch2.close();
        assertFalse(reg.isInstalled(id));
    }

    @Test
    public void h12CoremodTransformerReturnsCleanlyWithoutDuplicateLoginAbortAndVerifiesBytecode() throws Exception {
        String res = NetHandlerLoginServer.class.getName().replace('.', '/') + ".class";
        InputStream in = NetHandlerLoginServer.class.getClassLoader().getResourceAsStream(res);
        assertNotNull("NetHandlerLoginServer class bytes must be on test classpath", in);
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
                "net.minecraft.server.network.NetHandlerLoginServer",
                "net.minecraft.server.network.NetHandlerLoginServer",
                orig);
        assertNotNull(transformed);
        assertFalse(java.util.Arrays.equals(orig, transformed));

        StringWriter sw = new StringWriter();
        CheckClassAdapter.verify(new ClassReader(transformed),
                NetHandlerLoginServer.class.getClassLoader(), false, new PrintWriter(sw));
        assertEquals("ASM verification output must be empty: " + sw, "", sw.toString());

        // Confirm DuplicateLoginAbort class was deleted (no exception-driven flow).
        try {
            Class.forName("io.github.codfish789.unilogin.coremod.DuplicateLoginAbort");
            fail("DuplicateLoginAbort must be removed");
        } catch (ClassNotFoundException expected) {
            // expected
        }
    }

    @Test
    public void m08AndM01CachedReflectionFieldsResolveOn1122() {
        assertNotNull("floatingTickCount field must resolve", UniLoginRuntime.FLOATING_TICK_FIELD);
        assertNotNull("vehicleFloatingTickCount field must resolve", UniLoginRuntime.VEHICLE_FLOATING_TICK_FIELD);
        assertNotNull("foodSaturationLevel field must resolve", UniLoginRuntime.FOOD_SATURATION_FIELD);
        assertNotNull("Entity.fire field must resolve", UniLoginRuntime.ENTITY_FIRE_FIELD);
    }

    @Test
    public void h09AndM06StorageMariadbDdlH2FallbackAndOrphanPurge() throws Exception {
        assertEquals("assets/unilogin/sql/mysql.sql", Storage.ddlResourceFor(Storage.Type.MARIADB));
        assertNotNull(Storage.class.getClassLoader().getResourceAsStream(Storage.ddlResourceFor(Storage.Type.MARIADB)));

        File dir = new File("build/test-db/audit1122-purge-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        UniLoginConfig cfg = new UniLoginConfig();
        Storage st = Storage.open(cfg, dir);
        try {
            long now = 100L * 86_400_000L;
            Records.PendingRestore pr = new Records.PendingRestore();
            pr.playerKey = "orphan-1122";
            pr.accountId = null;
            pr.dimension = "0";
            pr.posX = 0; pr.posY = 64; pr.posZ = 0;
            pr.createdAt = 1_000L; pr.updatedAt = 1_000L;
            assertTrue(st.insertPendingRestore(pr));
            Records.PurgeResult res = st.purge(30, Collections.<String>emptySet(), now);
            assertEquals(0, res.accountsDeleted);
            assertEquals(1, res.restoresDeleted);
            assertNull(st.findPendingRestore("orphan-1122"));
        } finally {
            st.close();
        }

        File dirLegacy = new File("build/test-db/audit1122-h2-legacy-" + System.nanoTime());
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
        File dir = new File("build/test-db/audit1122-cfg-" + System.nanoTime());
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

        File dir = new File("build/test-db/audit1122-log-" + System.nanoTime());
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

        assertTrue(BCryptSha256.verify("Test1122!".toCharArray(), BCryptSha256.hash("Test1122!".toCharArray(), 10)).isMatch());
    }
}
