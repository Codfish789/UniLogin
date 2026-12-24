package io.github.codfish789.unilogin.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.network.play.client.C01PacketChatMessage;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C15PacketClientSettings;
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
 * task-92 P0 regression: <b>packet-level reconnect probe</b> using real Netty
 * {@code EmbeddedChannel}s and the production {@link GuardChannelRegistry} +
 * {@link InboundGuard} pipeline installation logic (same code the runtime calls).
 *
 * <p>Bug being pinned: the old runtime kept a {@code Set<UUID> guardInstalled} and skipped
 * installation when the UUID was present. A same-UUID reconnect creates a new Netty
 * channel with an empty guard pipeline, so the second session had no {@code unilogin_guard}:
 * C07/C08/C02/C01/C0E passed through, no S23 resync was scheduled and C15 never reached
 * the locale callback. This probe registers the guard for a channel, closes/replaces the
 * connection repeatedly for the same UUID, and asserts on the NEW channel's pipeline:
 * C07/C08 (including negative X/Z) are dropped + resync scheduled, C01 is routed to the
 * chat handler (never forwarded), C15 reaches onClientLocale, a stale old channel is inert
 * and cannot touch the new session, closing the old channel does not detach the new guard,
 * and after authentication (locked=false) C07 passes through normally.</p>
 */
public class GuardReconnectProbeTest {

    /** Fake runtime side implementing the same contract as UniLoginRuntime. */
    private static final class FakeSink implements InboundGuard.Sink {
        final GuardChannelRegistry registry = new GuardChannelRegistry();
        boolean locked = true;
        final List<String> chats = new ArrayList<String>();
        final List<String> locales = new ArrayList<String>();
        final List<int[]> resyncs = new ArrayList<int[]>();
        final List<Runnable> mainTasks = new ArrayList<Runnable>();

        @Override
        public boolean isCurrentGuardChannel(UUID uuid, io.netty.channel.Channel channel) {
            boolean r = registry.isCurrent(uuid, channel);
            return r;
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
            task.run();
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
            // EmbeddedChannel appends its recording LastInboundHandler at construction. The
            // real server pipeline places unilogin_guard / packet_handler before that; do the
            // same here so inbound packets reach our guard first (otherwise the EmbeddedChannel
            // recorder would consume them before the guard).
            // EmbeddedChannel 4.0 requires at least one handler; it appends its recording
            // LastInboundHandler after the provided ones. Put our "packet_handler" capture
            // in front of the provided placeholder so unilogin_guard (installed before
            // "packet_handler") is the first inbound handler, as in the real server pipeline.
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

            // C07 dig at NEGATIVE X/Z (e.g. spawn x=-15, z=-107): must be dropped and resynced.
            write(c, new C07PacketPlayerDigging(0, -15, 64, -107, 1));
            assertTrue("cycle " + cycle + ": C07 must not reach packet_handler", c.forwarded.isEmpty());
            assertEquals("cycle " + cycle + ": C07 negative coords must schedule resync", 1, sink.resyncs.size());
            assertEquals(-15, sink.resyncs.get(0)[0]);
            assertEquals(64, sink.resyncs.get(0)[1]);
            assertEquals(-107, sink.resyncs.get(0)[2]);

            // C08 place at negative X/Z: dropped + resynced.
            write(c, new C08PacketPlayerBlockPlacement(-2, 70, -3, 1, null, 0f, 0f, 0f));
            assertTrue("cycle " + cycle + ": C08 must not reach packet_handler", c.forwarded.isEmpty());
            assertEquals("cycle " + cycle + ": C08 negative coords must schedule resync", 2, sink.resyncs.size());
            assertEquals(-2, sink.resyncs.get(1)[0]);
            assertEquals(70, sink.resyncs.get(1)[1]);
            assertEquals(-3, sink.resyncs.get(1)[2]);

            // C08 item use (-1,-1,-1): dropped, never resynced.
            write(c, new C08PacketPlayerBlockPlacement(-1, -1, -1, 255, null, 0f, 0f, 0f));
            assertTrue(c.forwarded.isEmpty());
            assertEquals("item-use (-1,-1,-1) must not resync", 2, sink.resyncs.size());

            // C01 chat must be consumed by the UniLogin handler, never forwarded to vanilla.
            write(c, new C01PacketChatMessage("/login SecretPass!1"));
            assertTrue("cycle " + cycle + ": locked C01 must not reach vanilla", c.forwarded.isEmpty());
            assertEquals("cycle " + cycle + ": C01 must be routed to onInboundChat", 1, sink.chats.size());
            assertEquals("/login SecretPass!1", sink.chats.get(0));

            // C15 late ClientSettings must reach onClientLocale even while locked (and is forwarded).
            write(c, new C15PacketClientSettings("zh_CN", 8, null, true, null, true));
            assertEquals("cycle " + cycle + ": C15 must reach onClientLocale", "zh_CN", sink.locales.get(sink.locales.size() - 1));
            assertEquals("C15 is not blocked", 1, c.forwarded.size());

            c.close();
            assertFalse("cycle " + cycle + ": closed channel must no longer count as guarded",
                    sink.registry.isInstalled(id));
            assertNull(sink.registry.current(id));
        }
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
        write(oldConn, new C07PacketPlayerDigging(0, -5, 64, -5, 1));
        write(oldConn, new C01PacketChatMessage("/login FromOldConnection!1"));
        assertTrue("stale old channel must not forward anything", oldConn.forwarded.isEmpty());
        assertTrue("stale old channel must not schedule resync for the new session", sink.resyncs.isEmpty());
        assertTrue("stale old channel must not route chat into the new session", sink.chats.isEmpty());

        // New channel still fully guarded.
        write(newConn, new C07PacketPlayerDigging(0, -15, 64, -107, 1));
        assertTrue(newConn.forwarded.isEmpty());
        assertEquals(1, sink.resyncs.size());
        assertEquals(-15, sink.resyncs.get(0)[0]);

        // Late close of the OLD channel must not remove the NEW channel's mapping/guard.
        oldConn.close();
        assertTrue("new mapping survives the old channel's close", sink.registry.isCurrent(id, newConn.channel));
        assertTrue(sink.registry.isInstalled(id));
        assertNotNull(newConn.channel.pipeline().get(InboundGuard.HANDLER_NAME));

        // New channel still blocks + resyncs after old close.
        write(newConn, new C08PacketPlayerBlockPlacement(-2, 70, -3, 1, null, 0f, 0f, 0f));
        assertTrue(newConn.forwarded.isEmpty());
        assertEquals(2, sink.resyncs.size());

        // Authenticated (locked=false): C07 passes through untouched, no resync.
        sink.locked = false;
        write(newConn, new C07PacketPlayerDigging(0, 5, 64, 6, 1));
        assertEquals("authenticated C07 must be forwarded", 1, newConn.forwarded.size());
        assertEquals(2, sink.resyncs.size());
        newConn.close();
        assertFalse(sink.registry.isInstalled(id));
    }

    @Test
    public void installIsDecidedByPipelineNotByUuidFlagAndFailsClosed() {
        UUID id = UUID.randomUUID();
        FakeSink sink = new FakeSink();

        // Channel whose pipeline has the guard handler already: idempotent, no duplicate.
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
}
