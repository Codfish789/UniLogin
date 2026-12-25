package io.github.codfish789.unilogin.mixin.client;

import io.github.codfish789.unilogin.client.ClientBootstrap;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * UX_STANDARD §4 client-side ghost protection (NeoForge 1.21.1, official Mojang names).
 *
 * <p>Blocks the local attack/use entry points of {@link Minecraft} while {@link ClientBootstrap}
 * reports an active UniLogin authentication lock (a Challenge was accepted on this connection and
 * the player is not authenticated yet). Cancelling at HEAD means no local prediction, no swing and
 * no serverbound attack/use/interact packets are produced, so no ghost blocks/holes appear; the
 * server-side cancellation + BlockUpdate resync remains as defence in depth. Exempt/auto-login
 * sessions, other servers, incompatibility and kick-pending states are never locked.</p>
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    /** Left-click held: would continue attacking / mining (continueDestroyBlock / attack). */
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockContinueAttack(boolean leftClick, CallbackInfo ci) {
        if (ClientBootstrap.isInteractionLocked()) {
            ci.cancel();
        }
    }

    /** Left-click press: would start an attack or block breaking (startDestroyBlock). */
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockStartAttack(CallbackInfoReturnable<Boolean> cir) {
        if (ClientBootstrap.isInteractionLocked()) {
            cir.setReturnValue(false);
            cir.cancel();
        }
    }

    /** Right-click / use: would use an item, place a block or interact (useItem / useItemOn / interact). */
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockStartUseItem(CallbackInfo ci) {
        if (ClientBootstrap.isInteractionLocked()) {
            ci.cancel();
        }
    }
}
