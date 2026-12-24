package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.forge.ForgeLoginGuard;

import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GenericFutureListener;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-side network guards for unauthenticated players.
 *
 * <ul>
 *   <li>Tab completion is dropped at the packet handler before vanilla/other mods compute
 *       suggestions (RUNTIME §4.1 #6).</li>
 *   <li>UX_STANDARD §5.2 (2b2t-style waiting room): a player locked inside {@code unilogin:void}
 *       is completely frozen. Every movement packet carrying a position is cancelled at HEAD and
 *       the client is immediately teleported back to its void anchor (zero throttling, look-only
 *       rotation packets pass through so the mouse can still look around).</li>
 * </ul>
 *
 * Authenticated and exempt players are left completely untouched.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    /**
     * task-76 P1-2: as soon as a player's play connection is created (before the vanilla join
     * packets / chunks / position are sent) mark it as pre-void pending so the send hook below can
     * suppress overworld world-data until the player is actually inside unilogin:void. Only done
     * when the effective isolation mode is void (explicit lockdown / fallback never filters).
     */
    @Inject(method = "<init>", at = @At("RETURN"))
    private void unilogin$beginPreVoidWindow(MinecraftServer server, Connection connection, ServerPlayer player,
                                              CallbackInfo ci) {
        try {
            ForgeLoginGuard.beginPreVoidWindow(player);
        } catch (Throwable t) {
            LOG.warn("UniLogin pre-void window hook failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * task-76 P1-2 + P0-1 player-info: every outbound play packet passes here. During the pre-void
     * join window world-data/entity/block/particle/position packets are dropped; while locked,
     * player-info (Tab) packets are stripped down to the player's own entry (the full Tab list is
     * re-sent after authentication via RuntimeBridge.restorePlayerList).
     */
    @Inject(method = "send", at = @At("HEAD"), cancellable = true)
    private void unilogin$filterOutbound(Packet<?> packet, CallbackInfo ci) {
        try {
            ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (ForgeLoginGuard.shouldDropOutbound(player, packet)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // Never let the outbound filter fault break the packet pipeline.
            LOG.warn("UniLogin outbound packet filter failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * task-104: the 1-arg {@code send(Packet)} delegates to this 2-arg overload, and vanilla's
     * chat/system-message paths call THIS overload directly ({@code ServerPlayer.sendMessage} →
     * {@code connection.send(packet, listener)}), bypassing a 1-arg-only hook. Injecting both
     * ensures locked chat / join-leave / death system messages and every other filtered packet are
     * dropped no matter which overload the sender used. 1.17.1 SRG: send(Packet)=m_141995_,
     * send(Packet, GenericFutureListener)=m_9831_.
     */
    @Inject(
            method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/util/concurrent/GenericFutureListener;)V",
            at = @At("HEAD"),
            cancellable = true)
    private void unilogin$filterOutboundWithListener(Packet<?> packet,
            GenericFutureListener<? extends Future<? super Void>> listener, CallbackInfo ci) {
        try {
            ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (ForgeLoginGuard.shouldDropOutbound(player, packet)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin outbound packet filter (listener overload) failed: {}", t.getClass().getSimpleName());
        }
    }

    @Inject(method = "handleCustomCommandSuggestions", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedCommandSuggestions(ServerboundCommandSuggestionPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (ForgeLoginGuard.isLocked(player)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // Fail-closed for suggestions: a guard fault must not expose command/player names.
            LOG.error("UniLogin tab-completion guard failed: {}", t.getClass().getName());
            ci.cancel();
        }
    }

    /**
     * Immediate void-freeze correction. Cancelling at HEAD means vanilla never applies the
     * client-predicted position at all; the player's authoritative position stays at the anchor
     * and the teleport packet snaps the client back. Pure rotation packets (hasPosition() == false)
     * are not cancelled, so mouse-look keeps working.
     */
    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void unilogin$freezeVoidMovement(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (ForgeLoginGuard.freezeVoidMovement(player, packet)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // Fail-closed for movement: a guard fault must not let a frozen player walk away.
            LOG.error("UniLogin void movement guard failed: {}", t.getClass().getName());
            ci.cancel();
        }
    }
}
