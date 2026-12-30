package io.github.codfish789.unilogin.server;

import cpw.mods.fml.common.network.internal.FMLProxyPacket;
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
 * <p><b>C-04 &amp; H-11 remediation:</b></p>
 * <ul>
 *   <li>Chat interception ({@link C01PacketChatMessage}) runs for BOTH locked and authenticated
 *       players so post-auth {@code /changepassword}, {@code /unregister}, {@code /login},
 *       {@code /register}, {@code /logout} commands never leak plaintext passwords to
 *       {@code latest.log}.</li>
 *   <li>Locked players use a strict deny-by-default allowlist matching 1.12.2: only keep-alive,
 *       movement/look (immediately clamped by tick anchor), client settings, and custom payloads
 *       strictly on {@code unilogin:auth} + required FML handshake/registration channels
 *       ({@code FML|HS}, {@code REGISTER}, {@code UNREGISTER}). All other packets (including
 *       {@code C16PacketClientStatus}, {@code C14PacketTabComplete}, arbitrary custom payloads,
 *       dig/place/use/inventory/abilities/signs/mod packets) are dropped.</li>
 * </ul>
 */
final class InboundGuard extends ChannelInboundHandlerAdapter {

    static final String HANDLER_NAME = "unilogin_guard";
    static final String PACKET_HANDLER_NAME = "packet_handler";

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
        // H-11: intercept C01PacketChatMessage BEFORE the locked check so post-auth
        // UniLogin commands (/changepassword, /unregister, /login, ...) never hit vanilla logs.
        if (msg instanceof C01PacketChatMessage) {
            String text = ((C01PacketChatMessage) msg).func_149439_c();
            if (sink.onInboundChat(uuid, text)) {
                ReferenceCountUtil.release(msg);
                return;
            }
            ctx.fireChannelRead(msg);
            return;
        }
        if (sink.isLocked(uuid)) {
            if (msg instanceof C07PacketPlayerDigging || msg instanceof C08PacketPlayerBlockPlacement) {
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
                    scheduleResync(bx, by, bz);
                    if (msg instanceof C08PacketPlayerBlockPlacement) {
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
            if (!isAllowedWhileLocked(msg)) {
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

    /** Strict deny-by-default C2S allowlist while locked (C-04). */
    static boolean isAllowedWhileLocked(Object msg) {
        if (msg instanceof C00PacketKeepAlive
                || msg instanceof C03PacketPlayer
                || msg instanceof C15PacketClientSettings) {
            return true;
        }
        if (msg instanceof C17PacketCustomPayload) {
            return isAllowedCustomPayloadChannel(((C17PacketCustomPayload) msg).func_149559_c());
        }
        if (msg instanceof FMLProxyPacket) {
            return isAllowedCustomPayloadChannel(((FMLProxyPacket) msg).channel());
        }
        return false;
    }

    static boolean isAllowedCustomPayloadChannel(String channel) {
        return NetworkChannel.NAME.equals(channel)
                || "FML|HS".equals(channel)
                || "REGISTER".equals(channel)
                || "UNREGISTER".equals(channel);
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

    static int[] adjacentPlacement(int clickedX, int clickedY, int clickedZ, int face) {
        if (face < 0 || face > 5) {
            return null;
        }
        net.minecraft.util.EnumFacing dir = net.minecraft.util.EnumFacing.getFront(face);
        if (dir == null) {
            return null;
        }
        int ay = clickedY + dir.getFrontOffsetY();
        if (ay < 0 || ay >= 256) {
            return null;
        }
        return new int[]{clickedX + dir.getFrontOffsetX(), ay, clickedZ + dir.getFrontOffsetZ()};
    }

    static boolean shouldResyncBlock(int x, int y, int z) {
        return x != Integer.MIN_VALUE && y >= 0 && y < 256;
    }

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
