package io.github.codfish789.unilogin.fabric.client.mixin;

import io.github.codfish789.unilogin.fabric.client.ClientAuthState;
import io.github.codfish789.unilogin.fabric.client.LoginScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Client-side guards:
 * <ul>
 *   <li>Popup suppression: while the modal LoginScreen is active, other mods cannot replace it with
 *       their own screens. Only the login screen itself, the vanilla disconnect screen and the title
 *       screen may replace it; closing to null is handled internally by {@link LoginScreen}.</li>
 *   <li>Local interaction lock (task-36): while this connection is on a UniLogin-protected server
 *       and has accepted a Challenge but is not yet authenticated (CHAT mode, GUI, or a pending
 *       REAUTH), local attack / block breaking / item use / block placement / entity interaction
 *       are cancelled before the client predicts them. This prevents client-side "ghost holes"
 *       when the server rejects the action; after authentication the lock clears and normal play
 *       resumes. Singleplayer, other servers and auto-login/exempt sessions never accept a
 *       Challenge, so they are never locked here.</li>
 * </ul>
 */
@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    @Shadow
    public Screen currentScreen;

    @Inject(method = "openScreen", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardScreen(Screen screen, CallbackInfo ci) {
        if (this.currentScreen instanceof LoginScreen && screen != null
                && !(screen instanceof LoginScreen)
                && !(screen instanceof DisconnectedScreen)
                && !(screen instanceof TitleScreen)) {
            ci.cancel();
        }
    }

    /** Left click / attack key press: no local entity attack or block-break start while pending auth. */
    @Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardDoAttack(CallbackInfoReturnable<Boolean> cir) {
        if (ClientAuthState.isInteractionLocked()) {
            cir.setReturnValue(false);
        }
    }

    /** Held left click mining progress: do not start/continue local breaking or predict block removal. */
    @Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardBlockBreaking(boolean breaking, CallbackInfo ci) {
        if (ClientAuthState.isInteractionLocked()) {
            ci.cancel();
        }
    }

    /** Right click: no local item use, block placement prediction or entity interaction. */
    @Inject(method = "doItemUse", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardItemUse(CallbackInfo ci) {
        if (ClientAuthState.isInteractionLocked()) {
            ci.cancel();
        }
    }
}
