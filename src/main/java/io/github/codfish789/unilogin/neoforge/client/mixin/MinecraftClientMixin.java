package io.github.codfish789.unilogin.neoforge.client.mixin;

import io.github.codfish789.unilogin.neoforge.client.ClientAuthState;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Client-side input guards (task-36): while this connection is on a UniLogin-protected server and
 * has accepted a Challenge but is not yet authenticated (CHAT mode, GUI, or a pending REAUTH),
 * local attack / block breaking / item use are cancelled before the client predicts them. This
 * prevents client-side "ghost holes" when the server rejects the action; after authentication the
 * lock clears and normal play resumes. Singleplayer, other servers and auto-login/exempt sessions
 * never accept a Challenge, so they are never locked here.
 *
 * <p>26.4.1 names: {@code doAttack -> startAttack}, {@code handleBlockBreaking -> continueAttack},
 * {@code doItemUse -> startUseItem}. The screen popup guard lives in {@link GuiMixin} because
 * 26.4.1 moved current-screen management from Minecraft to {@code net.minecraft.client.gui.Gui}.</p>
 */
@Mixin(Minecraft.class)
public abstract class MinecraftClientMixin {
    /** Left click / attack key press: no local entity attack or block-break start while pending auth. */
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardDoAttack(CallbackInfoReturnable<Boolean> cir) {
        if (ClientAuthState.isInteractionLocked()) {
            cir.setReturnValue(false);
        }
    }

    /** Held left click mining progress: do not start/continue local breaking or predict block removal. */
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardBlockBreaking(boolean breaking, CallbackInfo ci) {
        if (ClientAuthState.isInteractionLocked()) {
            ci.cancel();
        }
    }

    /** Right click: no local item use, block placement prediction or entity interaction. */
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardItemUse(CallbackInfo ci) {
        if (ClientAuthState.isInteractionLocked()) {
            ci.cancel();
        }
    }
}
