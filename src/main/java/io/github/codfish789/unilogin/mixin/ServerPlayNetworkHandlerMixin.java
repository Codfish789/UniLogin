package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.text.Text;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Disconnect cleanup: when a player connection ends (quit, kick, timeout, /logout kick, shutdown),
 * notify AuthManager so the session, anchor, attempts and metadata filter state are released.
 * Bridge metadata state is dropped by AuthManager.onPlayerQuit → bridge.onInfoDisconnect.
 */
@Mixin(ServerPlayNetworkHandler.class)
public abstract class ServerPlayNetworkHandlerMixin {
    @Inject(method = "onDisconnected", at = @At("HEAD"))
    private void unilogin$onDisconnected(Text reason, CallbackInfo ci) {
        ServerPlayerEntity player = ((ServerPlayNetworkHandler) (Object) this).player;
        AuthManager rm = UniLoginFabric.runtime();
        if (player == null) {
            return;
        }
        try {
            if (rm != null) {
                rm.onPlayerQuit(player.getUuid());
            }
        } catch (Throwable t) {
            UniLoginFabric.LOG.warn("UniLogin quit hook failed: {}", t.getClass().getSimpleName());
        }
    }
}
