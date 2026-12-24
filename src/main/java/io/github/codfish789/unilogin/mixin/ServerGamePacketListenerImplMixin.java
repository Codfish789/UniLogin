package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.core.LoginGuard;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * UX_STANDARD §4: while a session is locked (unauthenticated/verifying), client Tab-completion
 * requests are dropped at the packet handler before vanilla/other mods compute suggestions, so
 * no command list or online-player names leak. Authenticated, exempt and other-server players are
 * untouched; executing chat commands does not use this handler.
 *
 * <p>NeoForge 20.4.253 runs official Mojang names at runtime, so no refmap is required.</p>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    @Inject(method = "handleCustomCommandSuggestions", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedCommandSuggestions(ServerboundCommandSuggestionPacket packet, CallbackInfo ci) {
        try {
            ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
            if (LoginGuard.isLocked(player)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // Fail-closed for suggestions: a guard fault must not expose command/player names.
            LOG.error("UniLogin tab-completion guard failed: {}", t.getClass().getName());
            ci.cancel();
        }
    }
}
