package io.github.codfish789.unilogin.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.ReferenceCountUtil;
import net.minecraft.entity.player.EntityPlayerMP;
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
 * <p>If the guard cannot be installed (unexpected pipeline shape), Forge-event fallback
 * handlers still cancel interactions and chat; the limitation is recorded in
 * docs/VERIFICATION.md.</p>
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
            if (msg instanceof C15PacketClientSettings) {
                String lang = readLanguage((C15PacketClientSettings) msg);
                if (lang != null) {
                    rt.onClientLocale(uuid, lang);
                }
            }
            if (rt.isLocked(uuid)) {
                if (msg instanceof C01PacketChatMessage) {
                    String text = ((C01PacketChatMessage) msg).func_149439_c();
                    EntityPlayerMP p = rt.findOnlinePlayer(uuid);
                    boolean consumed = false;
                    if (p != null) {
                        consumed = rt.onInboundChat(p, text);
                    }
                    if (consumed) {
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
                        final int fx = bx;
                        final int fy = by;
                        final int fz = bz;
                        final UUID id = uuid;
                        rt.runOnMain(new Runnable() {
                            @Override
                            public void run() {
                                rt.resyncBlock(id, fx, fy, fz);
                            }
                        });
                    }
                    ReferenceCountUtil.release(msg);
                    return;
                }
            }
        }
        ctx.fireChannelRead(msg);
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
