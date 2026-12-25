package io.github.codfish789.unilogin.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.entity.player.EntityPlayerMP;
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
 *   <li>{@link CPacketCustomPayload} — only channel {@code unilogin:auth};</li>
 *   <li>{@link CPacketKeepAlive}, {@link CPacketConfirmTeleport}, {@link CPacketClientSettings};</li>
 *   <li>{@link CPacketPlayer} family (movement/look) — allowed through so the tick anchor
 *       enforcement can pull the player back to the anchor (lockdown keeps the map visible);
 *       look-only updates are harmless. Every other packet is denied by default, including
 *       {@code CPacketSpectate}, digging/placement/use/item, inventory/container, entity
 *       interaction, animation, entity actions/input, creative, abilities, signs, recipes,
 *       held-item, vehicle, tab-complete, resource-pack, spectate, etc.</li>
 * </ul>
 *
 * <p>Denied dig/use packets trigger an authoritative block (+ six neighbours) and full inventory
 * resync so vanilla client prediction cannot leave ghost blocks or ghost items. Negative and
 * positive coordinates use the same {@link BlockPos} logic.</p>
 *
 * <p>Authenticated players: only UniLogin root commands are intercepted (log redaction); every
 * other packet passes through untouched. Client settings refresh the player locale immediately.</p>
 */
final class InboundGuard extends ChannelInboundHandlerAdapter {

    private final UUID uuid;

    InboundGuard(UUID uuid) {
        this.uuid = uuid;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof Packet)) {
            ctx.fireChannelRead(msg);
            return;
        }
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt == null) {
            ctx.fireChannelRead(msg);
            return;
        }
        if (msg instanceof CPacketClientSettings) {
            String lang = ((CPacketClientSettings) msg).getLang();
            if (lang != null) {
                rt.onClientLocale(uuid, lang);
            }
        }
        boolean locked = rt.isInboundLocked(uuid);
        if (msg instanceof CPacketChatMessage) {
            String text = ((CPacketChatMessage) msg).getMessage();
            EntityPlayerMP p = rt.findOnlinePlayer(uuid);
            boolean consumed = false;
            if (p != null) {
                consumed = rt.onInboundChat(p, text);
            } else if (locked) {
                consumed = true;
            }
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
            final EntityPlayerMP p = rt.findOnlinePlayer(uuid);
            if (p != null) {
                final BlockPos resyncPos = resyncPosition(msg);
                final boolean resyncInv = resyncInventory(msg);
                if (resyncPos != null || resyncInv) {
                    rt.runOnMain(new Runnable() {
                        @Override
                        public void run() {
                            if (resyncPos != null) {
                                rt.resyncBlockAndNeighbors(p, resyncPos);
                            }
                            if (resyncInv) {
                                rt.resyncInventory(p);
                            }
                        }
                    });
                }
            }
            ReferenceCountUtil.release(msg);
            return;
        }
        ctx.fireChannelRead(msg);
    }

    /** Strict allow-list for a locked connection; everything not listed is dropped. */
    private static boolean isAllowedWhileLocked(Object msg) {
        if (msg instanceof CPacketPlayer) {
            return true; // movement/look: tick anchor enforcement pulls position back every tick
        }
        if (msg instanceof CPacketKeepAlive || msg instanceof CPacketConfirmTeleport
                || msg instanceof CPacketClientSettings) {
            return true;
        }
        if (msg instanceof CPacketCustomPayload) {
            return "unilogin:auth".equals(((CPacketCustomPayload) msg).getChannelName());
        }
        // Forge's NetworkDispatcher (fml:packet_handler) sits BEFORE the vanilla packet_handler
        // and re-emits every registered-channel custom payload as an FMLProxyPacket, so the
        // guard actually sees an FMLProxyPacket on the unilogin:auth channel rather than
        // CPacketCustomPayload. Allow only our authentication channel here.
        if (msg instanceof FMLProxyPacket) {
            return "unilogin:auth".equals(((FMLProxyPacket) msg).channel());
        }
        return false;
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
