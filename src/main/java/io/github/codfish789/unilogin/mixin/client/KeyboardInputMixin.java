package io.github.codfish789.unilogin.mixin.client;

import io.github.codfish789.unilogin.client.ClientBootstrap;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-73 client-side local movement freeze for locked (unauthenticated) sessions.
 *
 * <p>Important: this hooks the TAIL of {@code KeyboardInput.tick(boolean, float)} - i.e. AFTER
 * vanilla has recomputed the movement impulses from the pressed keys. Clearing the input at the
 * start of the player tick (or in {@code tickMovement}/aiStep HEAD) is not enough because
 * {@code Input.tick}/{@code KeyboardInput.tick} refills the fields from the key mappings
 * afterwards (bug found by client-e2e on 1.20.1). At TAIL the fields stay zero for the whole
 * movement calculation, so W/A/S/D, jump, sneak and sprint produce no local displacement while
 * mouse look, GUI, chat and commands are untouched.</p>
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void unilogin$freezeInputAfterVanillaTick(boolean slow, float sneakSpeed, CallbackInfo ci) {
        if (!ClientBootstrap.isInteractionLocked()) {
            return;
        }
        KeyboardInput self = (KeyboardInput) (Object) this;
        self.up = false;
        self.down = false;
        self.left = false;
        self.right = false;
        self.jumping = false;
        self.shiftKeyDown = false;
        self.forwardImpulse = 0.0F;
        self.leftImpulse = 0.0F;
    }
}
