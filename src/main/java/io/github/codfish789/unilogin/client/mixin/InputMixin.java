package io.github.codfish789.unilogin.client.mixin;

import io.github.codfish789.unilogin.client.ClientState;

import net.minecraft.util.MovementInput;
import net.minecraft.util.MovementInputFromOptions;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * UX_STANDARD §5.2 client-side local movement freeze (2b2t-style waiting room): on 1.16.5 the
 * keyboard input is recomputed in {@code MovementInputFromOptions.tick(boolean)} (called from
 * {@code ClientPlayerEntity.tick} before movement is applied). Zeroing the movement fields at
 * TAIL — i.e. AFTER vanilla refilled them from the held keys — prevents WASD/space/shift/jump
 * from producing local movement prediction while locked. A HEAD-only hook would be overwritten by
 * the vanilla body. Mouse-look (yaw/pitch), chat commands and the login GUI are untouched.
 *
 * <p>Loaded only on the physical client via {@code unilogin.client.mixins.json} (registered by
 * {@code UniLoginMod} in the non-dedicated branch); dedicated servers never load this class.</p>
 */
@Mixin(MovementInputFromOptions.class)
public abstract class InputMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void unilogin$freezeMovementInput(boolean sneak, CallbackInfo ci) {
        try {
            if (ClientState.movementLocked()) {
                MovementInput self = (MovementInput) (Object) this;
                self.leftImpulse = 0.0F;
                self.forwardImpulse = 0.0F;
                self.up = false;
                self.down = false;
                self.left = false;
                self.right = false;
                self.jumping = false;
                self.shiftKeyDown = false;
            }
        } catch (Throwable ignored) {
            // never break the client input tick
        }
    }
}
