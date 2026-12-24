package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.forge.ForgeLoginGuard;

import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GenericFutureListener;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.IPacket;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.ServerPlayNetHandler;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CTabCompletePacket;
import net.minecraft.server.MinecraftServer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-side network guards for unauthenticated players on 1.16.5.
 *
 * <ul>
 *   <li>Tab completion is dropped at the packet handler before vanilla/other mods compute
 *       suggestions (RUNTIME §4.1 #6).</li>
 *   <li>UX_STANDARD §5.2 (2b2t-style waiting room): a player locked inside {@code unilogin:void}
 *       is completely frozen. Every movement packet carrying a position is cancelled at HEAD and
 *       the client is immediately teleported back to its void anchor (zero throttling, look-only
 *       rotation packets pass through so the mouse can still look around).</li>
 *   <li>task-76/96/104: both 1.16.5 {@code send} overloads are hooked at HEAD so the pre-void
 *       world-data filter, self-only player-info strip, locked metadata/chat filtering and
 *       UniLogin's own deliberate metadata-clear packets (META_BYPASS) work regardless of which
 *       overload vanilla's messaging paths use ({@code send(IPacket)} and
 *       {@code send(IPacket, GenericFutureListener)} — the 1.16.5 equivalent of the 1.17.1
 *       two-overload trap; {@code sendMessage} goes through the 2-arg overload).</li>
 * </ul>
 *
 * Authenticated and exempt players are left completely untouched.
 */
@Mixin(ServerPlayNetHandler.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    /**
     * task-76 P1-2: as soon as a player's play connection is created (before the vanilla join
     * packets / chunks / position are sent) mark it as pre-void pending so the send hook below can
     * suppress overworld world-data until the player is actually inside unilogin:void. Only done
     * when the effective isolation mode is void (explicit lockdown / fallback never filters).
     */
    @Inject(method = "<init>", at = @At("RETURN"))
    private void unilogin$beginPreVoidWindow(MinecraftServer server, NetworkManager connection,
                                              ServerPlayerEntity player, CallbackInfo ci) {
        try {
            ForgeLoginGuard.beginPreVoidWindow(player);
        } catch (Throwable t) {
            LOG.warn("UniLogin pre-void window hook failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * task-76 P1-2 + P0-1 player-info: every outbound play packet passes here. During the pre-void
     * join window world-data/entity/block/particle/position packets are dropped; while locked,
     * player-info (Tab) packets are stripped down to the player's own entry and metadata/chat are
     * filtered. 1.16.5 SRG: send(IPacket)=func_147359_a.
     */
    @Inject(method = "send", at = @At("HEAD"), cancellable = true)
    private void unilogin$filterOutbound(IPacket<?> packet, CallbackInfo ci) {
        try {
            ServerPlayerEntity player = ((ServerPlayNetHandler) (Object) this).player;
            if (ForgeLoginGuard.shouldDropOutbound(player, packet)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // Never let the outbound filter fault break the packet pipeline.
            LOG.warn("UniLogin outbound packet filter failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * task-104: the 2-arg {@code send(IPacket, GenericFutureListener)} overload is used directly
     * by vanilla chat/system-message paths ({@code ServerPlayer.sendMessage} →
     * {@code connection.send(packet, listener)}), bypassing a 1-arg-only hook. Injecting both
     * ensures locked chat / join-leave / death system messages and every other filtered packet are
     * dropped no matter which overload the sender used. 1.16.5 SRG: send(IPacket, listener)=func_211148_a.
     */
    @Inject(
            method = "send(Lnet/minecraft/network/IPacket;Lio/netty/util/concurrent/GenericFutureListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterOutboundWithListener(IPacket<?> packet,
            GenericFutureListener<? extends Future<? super Void>> listener, CallbackInfo ci) {
        try {
            ServerPlayerEntity player = ((ServerPlayNetHandler) (Object) this).player;
            if (ForgeLoginGuard.shouldDropOutbound(player, packet)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin outbound packet filter (listener overload) failed: {}", t.getClass().getSimpleName());
        }
    }

    @Inject(method = "handleCustomCommandSuggestions", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedCommandSuggestions(CTabCompletePacket packet, CallbackInfo ci) {
        try {
            ServerPlayerEntity player = ((ServerPlayNetHandler) (Object) this).player;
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
     * and the teleport packet snaps the client back. Pure rotation packets are not cancelled, so
     * mouse-look keeps working. 1.16.5 SRG: handleMovePlayer=func_147347_a.
     */
    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void unilogin$freezeVoidMovement(CPlayerPacket packet, CallbackInfo ci) {
        try {
            ServerPlayerEntity player = ((ServerPlayNetHandler) (Object) this).player;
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
