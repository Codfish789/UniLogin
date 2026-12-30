package io.github.codfish789.unilogin.forge.mixin;

import io.github.codfish789.unilogin.client.ClientState;
import io.github.codfish789.unilogin.client.UniLoginScreen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Client-side guards (UX_STANDARD.md §4 + modal GUI):
 * <ul>
 *   <li>Popup suppression: while the modal UniLogin GUI is active, other mods' screens cannot
 *       replace it. Only the login screen itself, the vanilla disconnect screen and the title
 *       screen may replace it; closing to null is internal (auth success / mode switch).</li>
 *   <li>Local interaction lock: while this connection is on a UniLogin-protected server and has
 *       accepted a Challenge but is not yet authenticated (GUI mode, CHAT mode or pending REAUTH),
 *       local attack / block breaking / item use / block placement are cancelled before the client
 *       predicts them. This prevents client-side ghost holes/blocks. Singleplayer, other servers and
 *       exempt/auto-login sessions never accept a Challenge, so they are never locked here. After
 *       authentication the lock clears and normal play resumes.</li>
 * </ul>
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardScreen(Screen screen, CallbackInfo ci) {
        // Use a normal field reference so ForgeGradle also remaps it in the production jar.
        if (((Minecraft) (Object) this).screen instanceof UniLoginScreen && screen != null
                && !(screen instanceof UniLoginScreen)
                && !(screen instanceof DisconnectedScreen)
                && !(screen instanceof TitleScreen)) {
            ci.cancel();
        }
    }

    /** Left click / attack key press: no local entity attack or block-break start while pending auth. */
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardAttack(CallbackInfoReturnable<Boolean> cir) {
        if (ClientState.isInteractionLocked()) {
            cir.setReturnValue(false);
        }
    }

    /** Held left click mining progress: do not continue local breaking or predict block removal. */
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardContinueAttack(boolean breaking, CallbackInfo ci) {
        if (ClientState.isInteractionLocked()) {
            ci.cancel();
        }
    }

    /** Right click: no local item use, block placement prediction or entity interaction. */
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardUseItem(CallbackInfo ci) {
        if (ClientState.isInteractionLocked()) {
            ci.cancel();
        }
    }
}
