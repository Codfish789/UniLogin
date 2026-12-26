package io.github.codfish789.unilogin.client.mixin;

import io.github.codfish789.unilogin.client.ClientState;

import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * UX_STANDARD §5.2 client-side local movement freeze (2b2t-style waiting room): once a UniLogin
 * Challenge was accepted and the session is not authenticated yet, zero the movement input after
 * vanilla computed it for this tick, so WASD/space/shift/jump never produce local movement
 * prediction. Mouse-look (yaw/pitch), chat commands and the login GUI are untouched.
 *
 * <p>Loaded only on the physical client via {@code unilogin.client.mixins.json} (registered by
 * {@code UniLoginMod} in the non-dedicated branch); dedicated servers never load this class.</p>
 */
@Mixin(KeyboardInput.class)
public abstract class InputMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void unilogin$freezeMovementInput(boolean sneak, CallbackInfo ci) {
        try {
            if (ClientState.movementLocked()) {
                Input self = (Input) (Object) this;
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
