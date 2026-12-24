package io.github.codfish789.unilogin.mixin.client;

import io.github.codfish789.unilogin.client.ClientBootstrap;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-73 client-side local movement freeze, second layer: while a UniLogin authentication lock
 * is active, clear residual velocity at the start of {@code aiStep} and again at the end so
 * knockback / gravity / creative-spectator flight cannot drift the player locally. Combined with
 * {@link KeyboardInputMixin} (which zeroes the input AFTER {@code KeyboardInput.tick} recomputes
 * it) pressing movement keys produces 0 local displacement. Mouse look, GUI, chat, commands and
 * the interaction (ghost) lock are unaffected; after authentication the lock clears immediately.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
    @Inject(method = "aiStep", at = @At("HEAD"))
    private void unilogin$freezeVelocityHead(CallbackInfo ci) {
        if (!ClientBootstrap.isInteractionLocked()) {
            return;
        }
        LocalPlayer self = (LocalPlayer) (Object) this;
        self.setDeltaMovement(Vec3.ZERO);
        self.setSprinting(false);
    }

    @Inject(method = "aiStep", at = @At("TAIL"))
    private void unilogin$freezeVelocityTail(CallbackInfo ci) {
        if (!ClientBootstrap.isInteractionLocked()) {
            return;
        }
        LocalPlayer self = (LocalPlayer) (Object) this;
        self.setDeltaMovement(Vec3.ZERO);
        self.setSprinting(false);
        self.resetFallDistance();
    }
}
