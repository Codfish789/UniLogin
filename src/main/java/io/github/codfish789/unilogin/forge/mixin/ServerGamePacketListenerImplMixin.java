package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.forge.ForgeLoginGuard;
import io.github.codfish789.unilogin.forge.LockedPlayerView;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GenericFutureListener;
import net.minecraft.network.IPacket;
import org.spongepowered.asm.mixin.Unique;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.play.ServerPlayNetHandler;
import net.minecraft.network.play.client.CTabCompletePacket;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While a session is locked (unauthenticated), client Tab-completion requests are dropped at the
 * packet handler before vanilla/other mods compute suggestions. 1.15.2 target:
 * {@code ServerPlayNetHandler.processTabComplete(CTabCompletePacket)} HEAD (SRG
 * {@code func_195518_a}). Authenticated and exempt players are left completely untouched;
 * Brigadier command parsing for chat commands (/register, /login, ...) does not use this handler.
 */
@Mixin(ServerPlayNetHandler.class)
public abstract class ServerGamePacketListenerImplMixin implements LockedPlayerView.Holder {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    @Inject(method = "processTabComplete", at = @At("HEAD"), cancellable = true)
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

    @Unique
    private final LockedPlayerView unilogin$playerView = new LockedPlayerView();

    @Override
    public LockedPlayerView unilogin$view() {
        return unilogin$playerView;
    }

    // The one-argument overload delegates here. Filter before Netty schedules the write.
    @Inject(method = "sendPacket(Lnet/minecraft/network/IPacket;Lio/netty/util/concurrent/GenericFutureListener;)V",
            at = @At("HEAD"), cancellable = true)
    private void unilogin$filterLockedView(IPacket<?> packet,
            GenericFutureListener<? extends Future<? super Void>> listener, CallbackInfo ci) {
        ServerPlayerEntity player = ((ServerPlayNetHandler) (Object) this).player;
        if (unilogin$playerView.suppress(player, packet)) {
            ci.cancel();
        }
    }
}
