package io.github.codfish789.unilogin.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.CPacketAnimation;
import net.minecraft.network.play.client.CPacketChatMessage;
import net.minecraft.network.play.client.CPacketClickWindow;
import net.minecraft.network.play.client.CPacketClientSettings;
import net.minecraft.network.play.client.CPacketCloseWindow;
import net.minecraft.network.play.client.CPacketConfirmTransaction;
import net.minecraft.network.play.client.CPacketCreativeInventoryAction;
import net.minecraft.network.play.client.CPacketEnchantItem;
import net.minecraft.network.play.client.CPacketEntityAction;
import net.minecraft.network.play.client.CPacketHeldItemChange;
import net.minecraft.network.play.client.CPacketInput;
import net.minecraft.network.play.client.CPacketPlaceRecipe;
import net.minecraft.network.play.client.CPacketPlayerAbilities;
import net.minecraft.network.play.client.CPacketPlayerDigging;
import net.minecraft.network.play.client.CPacketPlayerTryUseItem;
import net.minecraft.network.play.client.CPacketPlayerTryUseItemOnBlock;
import net.minecraft.network.play.client.CPacketSpectate;
import net.minecraft.network.play.client.CPacketTabComplete;
import net.minecraft.network.play.client.CPacketUpdateSign;
import net.minecraft.network.play.client.CPacketUseEntity;
import net.minecraft.util.math.BlockPos;

import java.util.UUID;

/**
 * Per-connection Netty inbound guard installed right before 1.12.2's
 * {@code packet_handler}.
 *
 * <ul>
 *   <li>Locked players: chat packets never reach vanilla (so passwords/commands never hit
 *       {@code latest.log} or chat); UniLogin commands are routed to our command handler;
 *       interaction/inventory/use/dig/entity/animation/held-item/abilities/Tab packets are
 *       dropped; blocked dig/use packets trigger an authoritative block + inventory resync
 *       so the vanilla client's local prediction cannot leave ghost blocks or ghost items.</li>
 *   <li>Authenticated players: only UniLogin root commands are intercepted (log redaction);
 *       all other packets pass through untouched.</li>
 *   <li>Client settings: refreshes the player's locale immediately.</li>
 * </ul>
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
        if (rt != null) {
            if (msg instanceof CPacketClientSettings) {
                String lang = ((CPacketClientSettings) msg).getLang();
                if (lang != null) {
                    rt.onClientLocale(uuid, lang);
                }
            }
            boolean locked = rt.isLocked(uuid);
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
            } else if (locked && isBlockedWhileLocked(msg)) {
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
        }
        ctx.fireChannelRead(msg);
    }

    private static boolean isBlockedWhileLocked(Object msg) {
        return msg instanceof CPacketUseEntity
                || msg instanceof CPacketPlayerDigging
                || msg instanceof CPacketPlayerTryUseItemOnBlock
                || msg instanceof CPacketPlayerTryUseItem
                || msg instanceof CPacketHeldItemChange
                || msg instanceof CPacketAnimation
                || msg instanceof CPacketEntityAction
                || msg instanceof CPacketInput
                || msg instanceof CPacketClickWindow
                || msg instanceof CPacketConfirmTransaction
                || msg instanceof CPacketCreativeInventoryAction
                || msg instanceof CPacketEnchantItem
                || msg instanceof CPacketUpdateSign
                || msg instanceof CPacketPlayerAbilities
                || msg instanceof CPacketCloseWindow
                || msg instanceof CPacketPlaceRecipe
                || msg instanceof CPacketSpectate
                || msg instanceof CPacketTabComplete;
    }

    /** Position whose authoritative block state should be re-sent for a dropped packet, if any. */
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

    /** True when a dropped packet may have caused client-side inventory prediction. */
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
