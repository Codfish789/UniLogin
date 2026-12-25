package io.github.codfish789.unilogin.mixin.client;

import io.github.codfish789.unilogin.client.ClientRuntime;
import io.github.codfish789.unilogin.client.ClientState;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client tick and screen/attack gates (Fabric 1.13.2, Mixin; no Fabric API).
 *
 * <ul>
 *   <li>{@code tick()} HEAD → {@link ClientRuntime#tick}: connection-scoped reset, ClientState
 *       tick, local movement lock and GUI recovery;</li>
 *   <li>{@code setScreen(Screen)} HEAD → {@link ClientRuntime#shouldAllowScreen}: while locked in
 *       GUI mode, block the pause menu / inventory / other popups (allow GuiUniLogin, disconnect
 *       screens and an explicit CHAT switch), restoring the login screen instead;</li>
 *   <li>{@code doAttack()} / {@code doUse()} / {@code handleBlockBreaking(boolean)} / {@code doPick()}
 *       HEAD → cancel while a Challenge is pending (local attack / interact / dig / place
 *       prediction packets are not sent; the server-side inbound guard remains the authority).</li>
 * </ul>
 */
@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void unilogin$onTick(CallbackInfo ci) {
        ClientRuntime.tick((MinecraftClient) (Object) this);
    }

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void unilogin$onSetScreen(Screen screen, CallbackInfo ci) {
        try {
            if (!ClientRuntime.shouldAllowScreen(screen)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never break the client screen flow
        }
    }

    @Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
    private void unilogin$onAttack(CallbackInfo ci) {
        if (ClientState.interactionLocked()) {
            ci.cancel();
        }
    }

    @Inject(method = "doUse", at = @At("HEAD"), cancellable = true)
    private void unilogin$onUse(CallbackInfo ci) {
        if (ClientState.interactionLocked()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
    private void unilogin$onBlockBreaking(boolean breaking, CallbackInfo ci) {
        if (ClientState.interactionLocked()) {
            ci.cancel();
        }
    }

    @Inject(method = "doPick", at = @At("HEAD"), cancellable = true)
    private void unilogin$onPick(CallbackInfo ci) {
        if (ClientState.interactionLocked()) {
            ci.cancel();
        }
    }
}
