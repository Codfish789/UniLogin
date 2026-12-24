package io.github.codfish789.unilogin.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C01PacketChatMessage;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.network.play.client.C0BPacketEntityAction;
import net.minecraft.network.play.client.C0CPacketInput;
import net.minecraft.network.play.client.C0EPacketClickWindow;
import net.minecraft.network.play.client.C0FPacketConfirmTransaction;
import net.minecraft.network.play.client.C10PacketCreativeInventoryAction;
import net.minecraft.network.play.client.C11PacketEnchantItem;
import net.minecraft.network.play.client.C12PacketUpdateSign;
import net.minecraft.network.play.client.C13PacketPlayerAbilities;
import net.minecraft.network.play.client.C15PacketClientSettings;

import java.lang.reflect.Field;
import java.util.UUID;

/**
 * Per-connection Netty inbound guard installed right before {@code packet_handler}.
 *
 * <ul>
 *   <li>Locked players: chat packets never reach vanilla (so passwords/commands never hit
 *       {@code latest.log} or chat); UniLogin commands are routed to our command handler;
 *       inventory/container/use/dig/entity/animation/held-item/abilities packets are dropped.</li>
 *   <li>Client settings: refreshes the player's locale immediately (fixes the 1.7.10
 *       ClientSettings-late race without waiting for vanilla processing).</li>
 *   <li>Authenticated players: only UniLogin root commands are intercepted (log redaction);
 *       all other packets pass through untouched.</li>
 * </ul>
 *
 * <p><b>task-92 P0 (connection identity)</b>: each handler is bound to exactly one Netty
 * {@link io.netty.channel.Channel} (the connection it was installed on). It only acts while
 * {@link Sink#isCurrentGuardChannel(UUID, io.netty.channel.Channel)} confirms that this
 * channel is the UUID's current connection. A same-UUID reconnect creates a new channel;
 * the runtime installs a fresh guard there (decided by that channel's pipeline, never by a
 * UUID-keyed "already installed" flag), and the previous connection's guard becomes inert
 * (all late packets from the old channel are dropped).</p>
 *
 * <p>If the guard cannot be installed (unexpected pipeline shape), the runtime refuses to
 * run a partially protected session (fail-closed kick ERR_SERVER_BUSY); Forge-event
 * fallback handlers remain as an additional layer (documented in docs/VERIFICATION.md).</p>
 */
final class InboundGuard extends ChannelInboundHandlerAdapter {

    static final String HANDLER_NAME = "unilogin_guard";
    static final String PACKET_HANDLER_NAME = "packet_handler";

    /**
     * Narrow bridge to the runtime/registry so the guard policy and reconnect lifecycle can
     * be exercised with real Netty {@code EmbeddedChannel}s without booting Minecraft.
     */
    interface Sink {
        boolean isCurrentGuardChannel(UUID uuid, io.netty.channel.Channel channel);

        void onGuardChannelInactive(UUID uuid, io.netty.channel.Channel channel);

        void onClientLocale(UUID uuid, String language);

        boolean isLocked(UUID uuid);

        boolean onInboundChat(UUID uuid, String text);

        void runOnMain(Runnable task);

        void resyncBlock(UUID uuid, int x, int y, int z);
    }

    private final UUID uuid;
    private final io.netty.channel.Channel channel;
    private final Sink sink;

    InboundGuard(UUID uuid, io.netty.channel.Channel channel, Sink sink) {
        this.uuid = uuid;
        this.channel = channel;
        this.sink = sink;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        // task-92 P0: never act for a stale connection. After a same-UUID reconnect the old
        // channel's handler must not route commands/chat/locale for the new session.
        if (channel == null || sink == null || !sink.isCurrentGuardChannel(uuid, channel)) {
            ReferenceCountUtil.release(msg);
            return;
        }
        if (!(msg instanceof Packet)) {
            ctx.fireChannelRead(msg);
            return;
        }
        if (msg instanceof C15PacketClientSettings) {
            String lang = readLanguage((C15PacketClientSettings) msg);
            if (lang != null) {
                sink.onClientLocale(uuid, lang);
            }
        }
        if (sink.isLocked(uuid)) {
            if (msg instanceof C01PacketChatMessage) {
                String text = ((C01PacketChatMessage) msg).func_149439_c();
                if (sink.onInboundChat(uuid, text)) {
                    ReferenceCountUtil.release(msg);
                    return;
                }
            } else if (isBlockedWhileLocked(msg)) {
                // UX_STANDARD 4: when a locked player's dig/place packet is dropped,
                // send the real block state back (main thread) so client-side
                // prediction cannot leave ghost blocks/ghost holes.
                int bx = Integer.MIN_VALUE;
                int by = 0;
                int bz = 0;
                try {
                    if (msg instanceof C07PacketPlayerDigging) {
                        C07PacketPlayerDigging p = (C07PacketPlayerDigging) msg;
                        bx = p.func_149505_c();
                        by = p.func_149503_d();
                        bz = p.func_149502_e();
                    } else if (msg instanceof C08PacketPlayerBlockPlacement) {
                        C08PacketPlayerBlockPlacement p = (C08PacketPlayerBlockPlacement) msg;
                        bx = p.func_149576_c();
                        by = p.func_149571_d();
                        bz = p.func_149570_e();
                    }
                } catch (Throwable ignored) {
                    bx = Integer.MIN_VALUE;
                }
                if (shouldResyncBlock(bx, by, bz)) {
                    // Resync the clicked block first (C07 target or C08 support block).
                    scheduleResync(bx, by, bz);
                    if (msg instanceof C08PacketPlayerBlockPlacement) {
                        // task-98: a right-click block placement is predicted at the ADJACENT
                        // block (clicked + face offset) unless the clicked block is replaceable.
                        // Resyncing only the clicked/support coordinate left a predicted ghost
                        // at the placed position for raw C08 injections. Send the real state
                        // for both coordinates; face 255 (use item) has no adjacent block.
                        int face = -1;
                        try {
                            face = ((C08PacketPlayerBlockPlacement) msg).func_149568_f();
                        } catch (Throwable ignored) {
                            face = -1;
                        }
                        int[] adjacent = adjacentPlacement(bx, by, bz, face);
                        if (adjacent != null && shouldResyncBlock(adjacent[0], adjacent[1], adjacent[2])) {
                            scheduleResync(adjacent[0], adjacent[1], adjacent[2]);
                        }
                    }
                }
                ReferenceCountUtil.release(msg);
                return;
            }
        }
        ctx.fireChannelRead(msg);
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        try {
            if (sink != null) {
                sink.onGuardChannelInactive(uuid, channel != null ? channel : ctx.channel());
            }
        } catch (Throwable ignored) {
            // cleanup must never break channel close
        }
        super.channelInactive(ctx);
    }

    private void scheduleResync(int x, int y, int z) {
        final int fx = x;
        final int fy = y;
        final int fz = z;
        final UUID id = uuid;
        final Sink target = sink;
        target.runOnMain(new Runnable() {
            @Override
            public void run() {
                target.resyncBlock(id, fx, fy, fz);
            }
        });
    }

    /**
     * task-98: adjacent block position targeted by a C08 right-click placement for the given
     * face/side, or null when there is no adjacent block target.
     *
     * <ul>
     *   <li>face 255 = use item (no block placement) &rarr; null (clicked coordinate only, if valid);</li>
     *   <li>other invalid face values &rarr; null (only the clicked coordinate is resynced);</li>
     *   <li>faces 0..5 use the exact 1.7.10 {@code EnumFacing.getFront(face)} front offsets
     *       (DOWN 0: y-1, UP 1: y+1, NORTH 2: z-1, SOUTH 3: z+1, EAST 4: x-1, WEST 5: x+1 —
     *       1.7.10's EAST/WEST X signs are intentionally mirrored, matching the vanilla
     *       client/server placement prediction);</li>
     *   <li>negative X/Z are valid and produced normally (1.7.10 is an infinite horizontal
     *       world); Y must stay in 0..255, otherwise null (no adjacent resync).</li>
     * </ul>
     */
    static int[] adjacentPlacement(int clickedX, int clickedY, int clickedZ, int face) {
        if (face < 0 || face > 5) {
            return null; // 255 = item use, anything else unknown: no adjacent block target
        }
        net.minecraft.util.EnumFacing dir = net.minecraft.util.EnumFacing.getFront(face);
        if (dir == null) {
            return null;
        }
        int ay = clickedY + dir.getFrontOffsetY();
        if (ay < 0 || ay >= 256) {
            return null; // out of the 1.7.10 build-height range
        }
        return new int[]{clickedX + dir.getFrontOffsetX(), ay, clickedZ + dir.getFrontOffsetZ()};
    }

    /**
     * Whether a dropped C07/C08 carries block coordinates that must be resynced.
     *
     * <p>Only X == Integer.MIN_VALUE is the "could not parse / not a block" sentinel.
     * Negative X/Z are perfectly valid world coordinates (e.g. spawns at x=-15, z=-107):
     * the previous {@code bx >= 0 && by >= 0 && bz >= 0} filter silently skipped the
     * block-change resync for them, leaving client-side ghost holes/blocks after a locked
     * dig/place was rejected (sec-auditor P2-3). Y is the only dimension with a fixed
     * 1.7.10 range (0..255); C08 item use uses (-1,-1,-1), which fails the Y check.</p>
     */
    static boolean shouldResyncBlock(int x, int y, int z) {
        return x != Integer.MIN_VALUE && y >= 0 && y < 256;
    }

    private static boolean isBlockedWhileLocked(Object msg) {
        return msg instanceof C02PacketUseEntity
                || msg instanceof C07PacketPlayerDigging
                || msg instanceof C08PacketPlayerBlockPlacement
                || msg instanceof C09PacketHeldItemChange
                || msg instanceof C0APacketAnimation
                || msg instanceof C0BPacketEntityAction
                || msg instanceof C0CPacketInput
                || msg instanceof C0EPacketClickWindow
                || msg instanceof C0FPacketConfirmTransaction
                || msg instanceof C10PacketCreativeInventoryAction
                || msg instanceof C11PacketEnchantItem
                || msg instanceof C12PacketUpdateSign
                || msg instanceof C13PacketPlayerAbilities;
    }

    /** Read the first String field of C15PacketClientSettings (the language code); name-agnostic. */
    private static String readLanguage(C15PacketClientSettings packet) {
        try {
            for (Field f : C15PacketClientSettings.class.getDeclaredFields()) {
                if (f.getType() == String.class) {
                    f.setAccessible(true);
                    Object v = f.get(packet);
                    if (v instanceof String) {
                        return (String) v;
                    }
                }
            }
        } catch (Throwable ignored) {
            // best effort only
        }
        return null;
    }
}
