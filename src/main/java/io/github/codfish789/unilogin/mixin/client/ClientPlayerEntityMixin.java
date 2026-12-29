package io.github.codfish789.unilogin.mixin.client;

import io.github.codfish789.unilogin.client.ClientRuntime;
import io.github.codfish789.unilogin.client.ClientState;

import net.minecraft.entity.player.ClientPlayerEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Re-applies the local movement lock right before the client applies movement (in addition to the
 * KeyboardInput TAIL injection and the client tick), and zeroes velocity/sprint/fly state. This
 * guarantees that input filled by the key handler cannot leak into the tick's travel. Also clears
 * / suppresses remembered-password autofill on /logout, /unregister, and /changepassword (M-04).
 */
@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerEntityMixin {
    @Inject(method = "tickMovement", at = @At("HEAD"))
    private void unilogin$beforeTickMovement(CallbackInfo ci) {
        try {
            ClientRuntime.enforceMovementLock((ClientPlayerEntity) (Object) this);
        } catch (Throwable ignored) {
            // never break the client tick
        }
    }

    @Inject(method = "sendChatMessage", at = @At("HEAD"))
    private void unilogin$onSendChatMessage(String message, CallbackInfo ci) {
        try {
            ClientState.onOutgoingChatCommand(message);
        } catch (Throwable ignored) {
            // never break client chat sending
        }
    }
}
