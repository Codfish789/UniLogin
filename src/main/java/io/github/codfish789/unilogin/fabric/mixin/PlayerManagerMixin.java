package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.ClientConnection;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anti-impersonation: reject a new connection when the same account (UUID or case-insensitive
 * username) is already online, BEFORE vanilla kicks the existing player. The existing session is
 * never disturbed.
 */
@Mixin(PlayerManager.class)
public abstract class PlayerManagerMixin {
    @Inject(method = "onPlayerConnect", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicate(ClientConnection connection, ServerPlayerEntity player,
                                          ConnectedClientData clientData, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && s.rejectDuplicateConnection(connection, player)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never break vanilla login on a guard error
        }
    }
}
