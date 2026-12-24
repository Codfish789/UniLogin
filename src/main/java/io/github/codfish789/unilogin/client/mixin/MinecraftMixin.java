package io.github.codfish789.unilogin.client.mixin;

import io.github.codfish789.unilogin.client.ClientBootstrap;

import net.minecraft.client.Minecraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Client-side local interaction lock (UX standard §4): while this connection is on a
 * UniLogin-protected server and has accepted a Challenge but is not yet authenticated (GUI, CHAT
 * or a pending REAUTH), local left/right-click attack, block breaking and item use are cancelled
 * before the client predicts them. This prevents client-side "ghost holes"/predicted placement;
 * authenticated players, exempt/auto-login sessions, singleplayer and other servers never set
 * authPending and are never locked.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    /** Left click / attack key press: no local entity attack or block-break start while pending auth. */
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardStartAttack(CallbackInfoReturnable<Boolean> cir) {
        if (ClientBootstrap.isInteractionLocked()) {
            cir.setReturnValue(false);
        }
    }

    /** Held left click: no local block-breaking progress / predicted block removal while pending auth. */
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardContinueAttack(boolean breaking, CallbackInfo ci) {
        if (ClientBootstrap.isInteractionLocked()) {
            ci.cancel();
        }
    }

    /** Right click: no local item use, block placement prediction or entity interaction. */
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardStartUseItem(CallbackInfo ci) {
        if (ClientBootstrap.isInteractionLocked()) {
            ci.cancel();
        }
    }
}
