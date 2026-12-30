package io.github.codfish789.unilogin.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.play.client.CPacketKeepAlive;
import net.minecraft.network.play.client.CPacketChatMessage;
import net.minecraft.network.play.client.CPacketPlayer;
import net.minecraft.network.play.client.CPacketPlayerDigging;
import net.minecraft.network.play.client.CPacketPlayerTryUseItemOnBlock;
import net.minecraft.network.play.client.CPacketPlayerTryUseItem;
import net.minecraft.network.play.client.CPacketClientSettings;
import net.minecraft.network.play.client.CPacketSpectate;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.EnumHandSide;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Retrofit 2026-12-25 (task-92 P0 / C2S allow-list): packet-level reconnect probe using real
 * Netty {@code EmbeddedChannel}s and the production {@link GuardChannelRegistry} +
 * {@link InboundGuard} installation logic.
 *
 * <p>Pins: a same-UUID reconnect on a NEW channel always gets a fresh guard (the old
 * UUID-keyed Set skipped it); C07/C08 (incl. negative X/Z and C08 face-adjacent placement)
 * are dropped and resynced; C18 spectate and all non-allow-listed packets are denied;
 * C01 is routed to onInboundChat (never forwarded); C15 reaches onClientLocale and is
 * forwarded; C00 keep-alive and C03 movement are forwarded; stale old channels are inert;
 * an authenticated session passes everything untouched.</p>
 */
public class GuardReconnectProbeTest {

    private static final class FakeSink implements InboundGuard.Sink {
        final GuardChannelRegistry registry = new GuardChannelRegistry();
        boolean locked = true;
        boolean defer;
        final List<String> chats = new ArrayList<String>();
        final List<String> locales = new ArrayList<String>();
        final List<int[]> resyncs = new ArrayList<int[]>();
        final List<Runnable> mainTasks = new ArrayList<Runnable>();

        @Override
        public boolean isCurrentGuardChannel(UUID uuid, io.netty.channel.Channel channel) {
            return registry.isCurrent(uuid, channel);
        }

        @Override
        public void onGuardChannelInactive(UUID uuid, io.netty.channel.Channel channel) {
            registry.onInactive(uuid, channel);
        }

        @Override
        public void onClientLocale(UUID uuid, String language) {
            locales.add(language);
        }

        @Override
        public boolean isLocked(UUID uuid) {
            return locked;
        }

        @Override
        public boolean onInboundChat(UUID uuid, String text) {
            chats.add(text);
            return true;
        }

        @Override
        public void runOnMain(Runnable task) {
            mainTasks.add(task);
            if (!defer) {
                task.run();
            }
        }

        @Override
        public void resyncBlock(UUID uuid, int x, int y, int z) {
            resyncs.add(new int[]{x, y, z});
        }
    }

    private static final class Conn {
        final EmbeddedChannel channel;
        final List<Object> forwarded = new ArrayList<Object>();

        Conn() {
            channel = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
            String first = channel.pipeline().names().get(0);
            channel.pipeline().addBefore(first, "packet_handler", new ChannelInboundHandlerAdapter() {
                @Override
                public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
                    forwarded.add(msg);
                    ReferenceCountUtil.release(msg);
                }
            });
        }

        void close() {
            channel.close();
            channel.runPendingTasks();
        }
    }

    private static Conn connect(UUID id, FakeSink sink) {
        Conn c = new Conn();
        boolean ok = sink.registry.install(id, c.channel, sink);
        assertTrue("guard install must succeed on a fresh channel", ok);
        assertNotNull("NEW connection channel must have unilogin_guard installed",
                c.channel.pipeline().get(InboundGuard.HANDLER_NAME));
        assertTrue(sink.registry.isInstalled(id));
        assertSame(c.channel, sink.registry.current(id));
        return c;
    }

    private static void write(Conn c, Object packet) {
        c.channel.pipeline().fireChannelRead(packet);
        c.channel.runPendingTasks();
    }

    private static CPacketPlayerDigging dig(int x, int y, int z) {
        return new CPacketPlayerDigging(CPacketPlayerDigging.Action.START_DESTROY_BLOCK,
                new BlockPos(x, y, z), EnumFacing.UP);
    }

    private static CPacketPlayerTryUseItemOnBlock place(int x, int y, int z, int face) {
        EnumFacing dir = (face >= 0 && face < 6) ? EnumFacing.getFront(face) : null;
        return new CPacketPlayerTryUseItemOnBlock(new BlockPos(x, y, z), dir, EnumHand.MAIN_HAND, 0.5f, 0.5f, 0.5f);
    }

    @Test
    public void sameUuidReconnectGetsAFreshGuardEveryTime() {
        UUID id = UUID.randomUUID();
        FakeSink sink = new FakeSink();

        // ---- 3 consecutive sessions for the SAME UUID (old channel closed each time) ----
        for (int cycle = 1; cycle <= 3; cycle++) {
            Conn c = connect(id, sink);
            sink.locked = true;
            sink.chats.clear();
            sink.locales.clear();
            sink.resyncs.clear();
            c.forwarded.clear();

            // C07 dig at NEGATIVE X/Z: must be dropped and resynced.
            write(c, dig(-15, 64, -107));
            assertTrue("cycle " + cycle + ": C07 must not reach packet_handler", c.forwarded.isEmpty());
            assertEquals("cycle " + cycle + ": C07 negative coords must schedule resync", 1, sink.resyncs.size());
            assertEquals(-15, sink.resyncs.get(0)[0]);
            assertEquals(64, sink.resyncs.get(0)[1]);
            assertEquals(-107, sink.resyncs.get(0)[2]);

            // C08 place at negative X/Z, face UP(1): clicked + adjacent (-2,71,-3) both resynced.
            write(c, place(-2, 70, -3, 1));
            assertTrue("cycle " + cycle + ": C08 must not reach packet_handler", c.forwarded.isEmpty());
            assertEquals("cycle " + cycle + ": C08 must resync clicked + adjacent placed coords", 3, sink.resyncs.size());
            assertEquals(-2, sink.resyncs.get(1)[0]);
            assertEquals(70, sink.resyncs.get(1)[1]);
            assertEquals(-3, sink.resyncs.get(1)[2]);
            assertEquals(-2, sink.resyncs.get(2)[0]);
            assertEquals(71, sink.resyncs.get(2)[1]);
            assertEquals(-3, sink.resyncs.get(2)[2]);

            // C08 item use (-1,-1,-1): dropped, never resynced.
            write(c, new CPacketPlayerTryUseItem(EnumHand.MAIN_HAND));
            assertTrue(c.forwarded.isEmpty());
            assertEquals("item-use (-1,-1,-1) must not resync", 3, sink.resyncs.size());

            // C18 spectate (1.8.9 P0): denied by default (not in the allow-list), never forwarded.
            write(c, new CPacketSpectate(UUID.randomUUID()));
            assertTrue("C18 spectate must be denied while locked", c.forwarded.isEmpty());
            assertEquals(3, sink.resyncs.size());

            // C01 chat must be consumed by the UniLogin handler, never forwarded to vanilla.
            write(c, new CPacketChatMessage("/login SecretPass!1"));
            assertTrue("cycle " + cycle + ": locked C01 must not reach vanilla", c.forwarded.isEmpty());
            assertEquals("cycle " + cycle + ": C01 must be routed to onInboundChat", 1, sink.chats.size());
            assertEquals("/login SecretPass!1", sink.chats.get(0));

            // C15 late ClientSettings must reach onClientLocale even while locked (and is forwarded).
            write(c, new CPacketClientSettings("zh_CN", 8, EntityPlayer.EnumChatVisibility.FULL, true, 0, EnumHandSide.RIGHT));
            assertEquals("cycle " + cycle + ": C15 must reach onClientLocale", "zh_CN", sink.locales.get(sink.locales.size() - 1));
            assertEquals("C15 is allowed (forwarded)", 1, c.forwarded.size());

            // C00 keep-alive and C03 movement are allow-listed; all other non-listed packets are not.
            c.forwarded.clear();
            write(c, new CPacketKeepAlive(7));
            write(c, new CPacketPlayer(true));
            assertEquals("keep-alive + movement forwarded", 2, c.forwarded.size());

            c.close();
            assertFalse("cycle " + cycle + ": closed channel must no longer count as guarded",
                    sink.registry.isInstalled(id));
            assertNull(sink.registry.current(id));
        }
    }

    @Test
    public void queuedResyncIsDiscardedWhenConnectionChangesBeforeTick() {
        UUID id = UUID.randomUUID();
        FakeSink sink = new FakeSink();
        sink.defer = true;
        Conn oldConn = connect(id, sink);
        write(oldConn, dig(-5, 64, -5));
        assertEquals(1, sink.mainTasks.size());
        Conn newConn = connect(id, sink);
        sink.mainTasks.get(0).run();
        assertTrue(sink.resyncs.isEmpty());
        oldConn.close();
        newConn.close();
    }

    @Test
    public void staleOldChannelIsInertAndClosingItDoesNotDetachTheNewGuard() {
        UUID id = UUID.randomUUID();
        FakeSink sink = new FakeSink();

        Conn oldConn = connect(id, sink);
        sink.locked = true;
        sink.resyncs.clear();
        sink.chats.clear();

        // Same-UUID reconnect while the old channel has not finished closing yet.
        Conn newConn = connect(id, sink);
        assertTrue(sink.registry.isCurrent(id, newConn.channel));
        assertFalse("old channel is no longer current", sink.registry.isCurrent(id, oldConn.channel));
        assertNotNull("both pipelines have their own guard handler",
                oldConn.channel.pipeline().get(InboundGuard.HANDLER_NAME));

        // Packets from the stale old channel: dropped entirely (no resync/chat to the new session).
        write(oldConn, dig(-5, 64, -5));
        write(oldConn, new CPacketChatMessage("/login FromOldConnection!1"));
        write(oldConn, new CPacketSpectate(UUID.randomUUID()));
        assertTrue("stale old channel must not forward anything", oldConn.forwarded.isEmpty());
        assertTrue("stale old channel must not schedule resync for the new session", sink.resyncs.isEmpty());
        assertTrue("stale old channel must not route chat into the new session", sink.chats.isEmpty());

        // New channel still fully guarded.
        write(newConn, dig(-15, 64, -107));
        assertTrue(newConn.forwarded.isEmpty());
        assertEquals(1, sink.resyncs.size());
        assertEquals(-15, sink.resyncs.get(0)[0]);

        // Late close of the OLD channel must not remove the NEW channel's mapping/guard.
        oldConn.close();
        assertTrue("new mapping survives the old channel's close", sink.registry.isCurrent(id, newConn.channel));
        assertTrue(sink.registry.isInstalled(id));
        assertNotNull(newConn.channel.pipeline().get(InboundGuard.HANDLER_NAME));

        // New channel still blocks + resyncs after old close (clicked + adjacent for C08).
        write(newConn, place(-2, 70, -3, 1));
        assertTrue(newConn.forwarded.isEmpty());
        assertEquals(3, sink.resyncs.size());
        assertEquals(-2, sink.resyncs.get(2)[0]);
        assertEquals(71, sink.resyncs.get(2)[1]);
        assertEquals(-3, sink.resyncs.get(2)[2]);

        // Authenticated (locked=false): C07 passes through untouched, no resync.
        sink.locked = false;
        write(newConn, dig(5, 64, 6));
        assertEquals("authenticated C07 must be forwarded", 1, newConn.forwarded.size());
        assertEquals(3, sink.resyncs.size());
        newConn.close();
        assertFalse(sink.registry.isInstalled(id));
    }

    @Test
    public void installIsDecidedByPipelineNotByUuidFlagAndFailsClosed() {
        UUID id = UUID.randomUUID();
        FakeSink sink = new FakeSink();

        Conn c1 = connect(id, sink);
        int handlersAfterFirst = c1.channel.pipeline().names().size();
        assertTrue(sink.registry.install(id, c1.channel, sink));
        assertEquals("second install on same channel must not add a duplicate handler",
                handlersAfterFirst, c1.channel.pipeline().names().size());

        // A fresh channel for the SAME UUID (the old bug's scenario) must get a guard even
        // though the UUID is already known to the registry.
        Conn c2 = connect(id, sink);
        assertNotNull(c2.channel.pipeline().get(InboundGuard.HANDLER_NAME));
        assertFalse("reconnect must not reuse the old channel mapping", sink.registry.isCurrent(id, c1.channel));
        assertTrue(sink.registry.isCurrent(id, c2.channel));

        // Channel without a packet_handler target: install returns false (caller fails closed).
        EmbeddedChannel broken = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
        assertFalse("install must fail when packet_handler is absent", sink.registry.install(id, broken, sink));
        assertTrue("failed install must not replace the working mapping", sink.registry.isCurrent(id, c2.channel));
        broken.close();
    }

    @Test
    public void cancelledC08ResyncsClickedAndFaceAdjacentPlacementCoordinates() {
        UUID id = UUID.randomUUID();
        FakeSink sink = new FakeSink();
        Conn c = connect(id, sink);
        sink.locked = true;
        int cx = -10, cy = 64, cz = -20;

        // 1.8.9 EnumFacing.getFront(face): DOWN, UP, NORTH, SOUTH, WEST(-x), EAST(+x).
        int[][] expected = {
                {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}
        };
        for (int face = 0; face < 6; face++) {
            sink.resyncs.clear();
            write(c, place(cx, cy, cz, face));
            assertTrue("face " + face + " C08 must be dropped", c.forwarded.isEmpty());
            assertEquals("face " + face + ": clicked + adjacent placement resync", 2, sink.resyncs.size());
            assertEquals("face " + face + " clicked x", cx, sink.resyncs.get(0)[0]);
            assertEquals("face " + face + " clicked y", cy, sink.resyncs.get(0)[1]);
            assertEquals("face " + face + " clicked z", cz, sink.resyncs.get(0)[2]);
            assertEquals("face " + face + " placed x", cx + expected[face][0], sink.resyncs.get(1)[0]);
            assertEquals("face " + face + " placed y", cy + expected[face][1], sink.resyncs.get(1)[1]);
            assertEquals("face " + face + " placed z", cz + expected[face][2], sink.resyncs.get(1)[2]);
        }

        // face 255 = use item: no adjacent block target; only the clicked coordinate (if valid).
        sink.resyncs.clear();
        write(c, place(cx, cy, cz, 255));
        assertTrue(c.forwarded.isEmpty());
        assertEquals("face 255 must resync clicked only", 1, sink.resyncs.size());
        assertEquals(cx, sink.resyncs.get(0)[0]);

        // C08 item use at (-1,-1,-1) face 255: invalid Y -> no resync at all.
        sink.resyncs.clear();
        write(c, new CPacketPlayerTryUseItem(EnumHand.MAIN_HAND));
        assertTrue(c.forwarded.isEmpty());
        assertEquals("item-use (-1,-1,-1) must not resync", 0, sink.resyncs.size());

        // Unknown face: clicked only.
        sink.resyncs.clear();
        write(c, place(cx, cy, cz, 7));
        assertEquals("unknown face must resync clicked only", 1, sink.resyncs.size());

        // Y range: clicked y=255 + UP would be y=256 -> clicked only; y=0 + DOWN -> clicked only.
        sink.resyncs.clear();
        write(c, place(-10, 255, -20, 1));
        assertEquals("adjacent y=256 is invalid: clicked only", 1, sink.resyncs.size());
        assertEquals(255, sink.resyncs.get(0)[1]);
        sink.resyncs.clear();
        write(c, place(-10, 0, -20, 0));
        assertEquals("adjacent y=-1 is invalid: clicked only", 1, sink.resyncs.size());
        assertEquals(0, sink.resyncs.get(0)[1]);
        // Y boundaries that ARE valid: y=0 + UP -> adjacent y=1; y=255 + DOWN -> adjacent y=254.
        sink.resyncs.clear();
        write(c, place(-10, 0, -20, 1));
        assertEquals(2, sink.resyncs.size());
        assertEquals(1, sink.resyncs.get(1)[1]);
        sink.resyncs.clear();
        write(c, place(-10, 255, -20, 0));
        assertEquals(2, sink.resyncs.size());
        assertEquals(254, sink.resyncs.get(1)[1]);

        // C07 dig still resyncs ONLY the target block (no adjacent placement coordinate).
        sink.resyncs.clear();
        write(c, dig(-15, 64, -107));
        assertTrue(c.forwarded.isEmpty());
        assertEquals("C07 must resync its target only", 1, sink.resyncs.size());
        assertEquals(-15, sink.resyncs.get(0)[0]);
        assertEquals(64, sink.resyncs.get(0)[1]);
        assertEquals(-107, sink.resyncs.get(0)[2]);

        // Authenticated (locked=false): C08 placement is forwarded as-is, no resync.
        sink.locked = false;
        sink.resyncs.clear();
        write(c, place(-10, 64, -20, 1));
        assertEquals("authenticated C08 must be forwarded", 1, c.forwarded.size());
        assertEquals("authenticated C08 must not resync", 0, sink.resyncs.size());
        c.close();
    }
}
