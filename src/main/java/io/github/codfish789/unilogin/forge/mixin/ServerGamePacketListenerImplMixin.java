package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.forge.ForgeLoginGuard;

import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While a session is locked (unauthenticated), client Tab-completion requests are dropped at the
 * packet handler before vanilla/other mods compute suggestions. This matches RUNTIME §4.1 #6
 * ("unauthenticated players get no completion, or at least no command/online-player exposure").
 * Authenticated and exempt players are left completely untouched; Brigadier command parsing for
 * chat commands (/register, /login, ...) does not use this handler.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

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
}
