package io.github.codfish789.unilogin.neoforge.client.mixin;

import io.github.codfish789.unilogin.neoforge.client.ClientAuthState;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observes outbound chat commands so local /logout, /unregister, and /changepassword (/cp) clear or
 * suppress any remembered password stored in client.json.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "sendCommand", at = @At("HEAD"))
    private void unilogin$onSendCommand(String command, CallbackInfo ci) {
        ClientAuthState.onLocalAuthCommand(command);
    }
}
