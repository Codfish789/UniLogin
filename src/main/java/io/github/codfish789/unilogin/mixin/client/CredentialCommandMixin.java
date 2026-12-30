package io.github.codfish789.unilogin.mixin.client;

import io.github.codfish789.unilogin.client.ClientBootstrap;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Invalidate local autofill even if the server uses custom messages or disconnects immediately. */
@Mixin(ClientPacketListener.class)
abstract class CredentialCommandMixin {
    @Inject(method = "sendCommand", at = @At("HEAD"))
    private void unilogin$forgetOnCommand(String command, CallbackInfo ci) {
        ClientBootstrap.onOutgoingCommand(command);
    }

    @Inject(method = "sendUnsignedCommand", at = @At("HEAD"))
    private void unilogin$forgetOnUnsignedCommand(String command, CallbackInfoReturnable<Boolean> cir) {
        ClientBootstrap.onOutgoingCommand(command);
    }
}
