package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.forge.ForgeLoginGuard;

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
 * packet handler before vanilla/other mods compute suggestions. This matches RUNTIME 搂4.1 #6
 * ("unauthenticated players get no completion, or at least no command/online-player exposure").
 * Authenticated and exempt players are left completely untouched; Brigadier command parsing for
 * chat commands (/register, /login, ...) does not use this handler.
 */
@Mixin(ServerPlayNetHandler.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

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
}
