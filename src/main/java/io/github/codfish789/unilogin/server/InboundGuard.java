package io.github.codfish789.unilogin.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C00PacketKeepAlive;
import net.minecraft.network.play.client.C01PacketChatMessage;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C15PacketClientSettings;
import net.minecraft.network.play.client.C17PacketCustomPayload;

import java.lang.reflect.Field;
import java.util.UUID;

/**
 * Per-connection Netty inbound guard installed right before {@code packet_handler}.
 *
 * <p><b>Retrofit 2026-12-25 — locked players use a deny-by-default allow-list.</b> Only the
 * minimal packets needed to stay connected and authenticate are let through:</p>
 * <ul>
 *   <li>{@code C00PacketKeepAlive} — connection keepalive;</li>
 *   <li>{@code C01PacketChatMessage} — handed to {@code onInboundChat} (UniLogin commands and
 *       the three-wrong-password kick path); never forwarded verbatim while locked;</li>
 *   <li>{@code C03PacketPlayer} + subclasses — movement packets reach vanilla, whose position
 *       is immediately clamped back to the anchor by the runtime tick (lockdown keeps the
 *       map visible but frozen). All interaction/creative/inventory/spectate packets are
 *       denied;</li>
 *   <li>{@code C15PacketClientSettings} — refreshed into {@link Sink#onClientLocale} first
 *       (late ClientSettings / locale trio refresh), then forwarded;</li>
 *   <li>{@code C17PacketCustomPayload} — FML channel {@code unilogin:auth} auth frames plus
 *       Forge/FML handshake traffic.</li>
 * </ul>
 * <p>Everything else is dropped before vanilla handlers run: {@code C18PacketSpectate}
 * (spectate any entity), {@code C02PacketUseEntity}, {@code C07PacketPlayerDigging},
 * {@code C08PacketPlayerBlockPlacement}, held-item/animation/entity-action/input, window
 * close/click/confirm, creative slot, enchant, sign update, abilities, tab-complete, client
 * command/status, resource-pack status and any unknown future/mod packet.</p>
 *
 * <p>Dropped {@code C07}/{@code C08} packets trigger an authoritative
 * {@code S23PacketBlockChange} resync for the clicked block (and, for C08, the face-adjacent
 * placed block) so the client's local prediction cannot leave ghost blocks or ghost holes.</p>
 *
 * <p><b>Connection identity:</b> each handler is bound to exactly one Netty channel. It only
 * acts while {@link Sink#isCurrentGuardChannel(UUID, io.netty.channel.Channel)} confirms that
 * this channel is the UUID's current connection. A same-UUID reconnect creates a new channel;
 * the runtime installs a fresh guard there (decided by that channel's pipeline, never by a
 * UUID-keyed "already installed" flag), and the previous connection's guard becomes inert.
 * If the guard cannot be installed the runtime refuses to run a partially protected session
 * (fail-closed kick ERR_SERVER_BUSY).</p>
 */
final class InboundGuard extends ChannelInboundHandlerAdapter {

    static final String HANDLER_NAME = "unilogin_guard";
    static final String PACKET_HANDLER_NAME = "packet_handler";

    /** Narrow bridge to the runtime/registry so policy and reconnect lifecycle are testable with EmbeddedChannel. */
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
        // Never act for a stale connection. After a same-UUID reconnect the old channel's
        // handler must not route commands/chat/locale/resync for the new session.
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
        // Intercept UniLogin chat commands both while locked AND after authentication
        // so plaintext passwords (/login, /register, /changepassword, /unregister) never
        // reach vanilla command logging.
        if (msg instanceof C01PacketChatMessage) {
            String text = ((C01PacketChatMessage) msg).getMessage();
            if (sink.onInboundChat(uuid, text)) {
                ReferenceCountUtil.release(msg);
                return;
            }
            ctx.fireChannelRead(msg);
            return;
        }
        if (sink.isLocked(uuid)) {
            if (msg instanceof C07PacketPlayerDigging || msg instanceof C08PacketPlayerBlockPlacement) {
                // UX_STANDARD 4: dropped dig/place gets the real block state back so client
                // prediction cannot leave ghost blocks/holes.
                int bx = Integer.MIN_VALUE;
                int by = 0;
                int bz = 0;
                try {
                    net.minecraft.util.BlockPos pos = msg instanceof C07PacketPlayerDigging
                            ? ((C07PacketPlayerDigging) msg).getPosition()
                            : ((C08PacketPlayerBlockPlacement) msg).getPosition();
                    if (pos != null) {
                        bx = pos.getX();
                        by = pos.getY();
                        bz = pos.getZ();
                    }
                } catch (Throwable ignored) {
                    bx = Integer.MIN_VALUE;
                }
                if (shouldResyncBlock(bx, by, bz)) {
                    // Resync the clicked block first (C07 target or C08 support block).
                    scheduleResync(bx, by, bz);
                    if (msg instanceof C08PacketPlayerBlockPlacement) {
                        // A right-click placement is predicted at the ADJACENT block
                        // (clicked + face offset). Resyncing only the support coordinate left a
                        // predicted ghost at the placed position for raw C08 injections.
                        int face = -1;
                        try {
                            face = ((C08PacketPlayerBlockPlacement) msg).getPlacedBlockDirection();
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
            if (!isAllowedWhileLocked(msg)) {
                // Deny-by-default: C18 spectate, C02 use, C09/C0A/C0B/C0C, C0D/C0E/C0F,
                // C10 creative, C11 enchant, C12 sign, C13 abilities, C14 tab-complete, C16
                // client status, C0E click window, unknown/mod packets ...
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

    static boolean isAllowedCustomChannel(String channel) {
        return NetworkChannel.NAME.equals(channel)
                || "FML|HS".equals(channel)
                || "REGISTER".equals(channel)
                || "UNREGISTER".equals(channel);
    }

    /**
     * C2S allow-list for locked players (deny-by-default). C01/C07/C08 are handled explicitly
     * in {@link #channelRead}; everything else not listed here is dropped before vanilla.
     */
    static boolean isAllowedWhileLocked(Object msg) {
        if (msg instanceof C00PacketKeepAlive
                || msg instanceof C03PacketPlayer // includes C04/C05/C06
                || msg instanceof C15PacketClientSettings) {
            return true;
        }
        if (msg instanceof C17PacketCustomPayload) {
            return isAllowedCustomChannel(((C17PacketCustomPayload) msg).getChannelName());
        }
        // Forge 1.8.9's FML pipeline wraps inbound custom payloads into FMLProxyPacket
        // BEFORE this netty handler: allow ONLY unilogin:auth and required FML handshake channels.
        if (msg instanceof net.minecraftforge.fml.common.network.internal.FMLProxyPacket) {
            return isAllowedCustomChannel(
                    ((net.minecraftforge.fml.common.network.internal.FMLProxyPacket) msg).channel());
        }
        return false;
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
                if (target.isCurrentGuardChannel(id, channel) && target.isLocked(id)) {
                    target.resyncBlock(id, fx, fy, fz);
                }
            }
        });
    }

    /**
     * Adjacent block position targeted by a C08 right-click placement for the given face, or
     * null when there is no adjacent block target.
     *
     * <ul>
     *   <li>face 255 = use item (no block placement) &rarr; null (clicked coordinate only, if valid);</li>
     *   <li>other invalid face values &rarr; null (only the clicked coordinate is resynced);</li>
     *   <li>faces 0..5 use the 1.8.9 {@code EnumFacing.getFront(face)} offsets:
     *       DOWN(0) y-1, UP(1) y+1, NORTH(2) z-1, SOUTH(3) z+1, WEST(4) x-1, EAST(5) x+1;</li>
     *   <li>negative X/Z are valid and produced normally (infinite horizontal world); Y must
     *       stay in 0..255, otherwise null (no adjacent resync).</li>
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
            return null; // out of the 1.8.9 build-height range
        }
        return new int[]{clickedX + dir.getFrontOffsetX(), ay, clickedZ + dir.getFrontOffsetZ()};
    }

    /**
     * Whether a dropped C07/C08 carries block coordinates that must be resynced.
     *
     * <p>Only X == Integer.MIN_VALUE is the "could not parse / not a block" sentinel.
     * Negative X/Z are perfectly valid world coordinates (e.g. spawns at x=-15, z=-107);
     * the old {@code bx >= 0 && by >= 0 && bz >= 0} filter silently skipped the block-change
     * resync for them, leaving client-side ghost holes/blocks after a rejected dig/place.
     * Y is the only dimension with a fixed 1.8.9 range (0..255); C08 item use uses
     * (-1,-1,-1), which fails the Y check.</p>
     */
    static boolean shouldResyncBlock(int x, int y, int z) {
        return x != Integer.MIN_VALUE && y >= 0 && y < 256;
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
