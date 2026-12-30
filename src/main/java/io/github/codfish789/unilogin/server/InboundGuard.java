package io.github.codfish789.unilogin.server;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.CPacketChatMessage;
import net.minecraft.network.play.client.CPacketClickWindow;
import net.minecraft.network.play.client.CPacketClientSettings;
import net.minecraft.network.play.client.CPacketCloseWindow;
import net.minecraft.network.play.client.CPacketConfirmTeleport;
import net.minecraft.network.play.client.CPacketConfirmTransaction;
import net.minecraft.network.play.client.CPacketCreativeInventoryAction;
import net.minecraft.network.play.client.CPacketCustomPayload;
import net.minecraft.network.play.client.CPacketHeldItemChange;
import net.minecraft.network.play.client.CPacketKeepAlive;
import net.minecraft.network.play.client.CPacketPlayer;
import net.minecraft.network.play.client.CPacketPlayerDigging;
import net.minecraft.network.play.client.CPacketPlayerTryUseItem;
import net.minecraft.network.play.client.CPacketPlayerTryUseItemOnBlock;
import net.minecraftforge.fml.common.network.internal.FMLProxyPacket;
import net.minecraft.util.math.BlockPos;

import java.util.UUID;

/**
 * Per-connection Netty inbound (C2S) guard for 1.12.2 Forge, installed before the vanilla
 * {@code packet_handler}.
 *
 * <p><b>Fail-closed C2S allow-list (RETROFIT_CHECKLIST §3.1):</b> while locked (no session yet in
 * the join window, or UNAUTHENTICATED/AUTHENTICATING) only the minimal set needed for
 * authentication / chat commands / connection liveness reaches vanilla:</p>
 * <ul>
 *   <li>{@link CPacketChatMessage} — routed to {@code onInboundChat} (UniLogin commands only;
 *       non-command chat and non-whitelisted commands never reach vanilla chat/logs);</li>
 *   <li>{@link CPacketCustomPayload} / {@link FMLProxyPacket} — only {@code unilogin:auth} and
 *       required FML handshake channels ({@code FML|HS}, {@code REGISTER}, {@code UNREGISTER});</li>
 *   <li>{@link CPacketKeepAlive}, {@link CPacketConfirmTeleport}, {@link CPacketClientSettings};</li>
 *   <li>{@link CPacketPlayer} family (movement/look) — allowed through so the tick anchor
 *       enforcement can pull the player back to the anchor.</li>
 * </ul>
 */
final class InboundGuard extends ChannelInboundHandlerAdapter {

    static final String HANDLER_NAME = "unilogin_guard";
    static final String PACKET_HANDLER_NAME = "packet_handler";

    interface Sink {
        boolean isCurrentGuardChannel(UUID uuid, Channel channel);
        void onGuardChannelInactive(UUID uuid, Channel channel);
        void onClientLocale(UUID uuid, String language);
        boolean isInboundLocked(UUID uuid);
        boolean onInboundChat(UUID uuid, String text);
        void runOnMain(Runnable task);
        void resyncBlockAndInventory(UUID uuid, BlockPos resyncPos, boolean resyncInv);
    }

    private final UUID uuid;
    private final Channel channel;
    private final Sink sink;

    InboundGuard(UUID uuid, Channel channel, Sink sink) {
        this.uuid = uuid;
        this.channel = channel;
        this.sink = sink;
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        if (sink != null) {
            sink.onGuardChannelInactive(uuid, channel);
        }
        super.channelInactive(ctx);
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof Packet)) {
            ctx.fireChannelRead(msg);
            return;
        }
        if (sink == null) {
            ctx.fireChannelRead(msg);
            return;
        }
        if (!sink.isCurrentGuardChannel(uuid, channel)) {
            // Stale connection replaced by a newer session for the same UUID: never act on new state.
            ReferenceCountUtil.release(msg);
            return;
        }
        if (msg instanceof CPacketClientSettings) {
            String lang = ((CPacketClientSettings) msg).getLang();
            if (lang != null) {
                sink.onClientLocale(uuid, lang);
            }
        }
        boolean locked = sink.isInboundLocked(uuid);
        if (msg instanceof CPacketChatMessage) {
            String text = ((CPacketChatMessage) msg).getMessage();
            boolean consumed = sink.onInboundChat(uuid, text);
            if (consumed) {
                ReferenceCountUtil.release(msg);
                return;
            }
            ctx.fireChannelRead(msg);
            return;
        }
        if (locked) {
            if (isAllowedWhileLocked(msg)) {
                ctx.fireChannelRead(msg);
                return;
            }
            final BlockPos resyncPos = resyncPosition(msg);
            final boolean resyncInv = resyncInventory(msg);
            if (resyncPos != null || resyncInv) {
                sink.runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        if (sink.isCurrentGuardChannel(uuid, channel) && sink.isInboundLocked(uuid)) {
                            sink.resyncBlockAndInventory(uuid, resyncPos, resyncInv);
                        }
                    }
                });
            }
            ReferenceCountUtil.release(msg);
            return;
        }
        ctx.fireChannelRead(msg);
    }

    /** Strict allow-list for a locked connection; everything not listed is dropped. */
    static boolean isAllowedWhileLocked(Object msg) {
        if (msg instanceof CPacketPlayer) {
            return true; // movement/look: tick anchor enforcement pulls position back every tick
        }
        if (msg instanceof CPacketKeepAlive || msg instanceof CPacketConfirmTeleport
                || msg instanceof CPacketClientSettings) {
            return true;
        }
        if (msg instanceof CPacketCustomPayload) {
            return isAllowedCustomChannel(((CPacketCustomPayload) msg).getChannelName());
        }
        // Forge's NetworkDispatcher (fml:packet_handler) sits BEFORE the vanilla packet_handler
        // and re-emits every registered-channel custom payload as an FMLProxyPacket.
        if (msg instanceof FMLProxyPacket) {
            return isAllowedCustomChannel(((FMLProxyPacket) msg).channel());
        }
        return false;
    }

    private static boolean isAllowedCustomChannel(String ch) {
        return NetworkChannel.NAME.equals(ch)
                || "FML|HS".equals(ch)
                || "REGISTER".equals(ch)
                || "UNREGISTER".equals(ch);
    }

    /** Position whose authoritative block state should be re-sent for a denied packet, if any. */
    private static BlockPos resyncPosition(Object msg) {
        try {
            if (msg instanceof CPacketPlayerDigging) {
                return ((CPacketPlayerDigging) msg).getPosition();
            }
            if (msg instanceof CPacketPlayerTryUseItemOnBlock) {
                return ((CPacketPlayerTryUseItemOnBlock) msg).getPos();
            }
        } catch (Throwable ignored) {
            // malformed packet: nothing to resync
        }
        return null;
    }

    /** True when a denied packet may have caused client-side inventory prediction. */
    private static boolean resyncInventory(Object msg) {
        return msg instanceof CPacketClickWindow
                || msg instanceof CPacketHeldItemChange
                || msg instanceof CPacketPlayerTryUseItem
                || msg instanceof CPacketPlayerTryUseItemOnBlock
                || msg instanceof CPacketCreativeInventoryAction
                || msg instanceof CPacketConfirmTransaction
                || msg instanceof CPacketCloseWindow;
    }
}
