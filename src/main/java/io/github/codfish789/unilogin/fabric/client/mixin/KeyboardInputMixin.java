package io.github.codfish789.unilogin.fabric.client.mixin;

import io.github.codfish789.unilogin.fabric.client.ClientAuthState;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client-side movement-input lock (P0 2026-12-25): after the vanilla keyboard input has been
 * sampled, all movement axes/jump/sneak flags are zeroed while the connection is awaiting
 * authentication on a UniLogin server. This keeps {@code Input#hasMovementInput()} false and stops
 * any client-side movement intent from being generated; it is paired with
 * {@link ClientPlayerEntityMixin} (movement tick freeze) and the authoritative server-side
 * immediate correction. Looking around (mouse rotation) is unaffected.
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void unilogin$lockMovementInput(boolean slowDown, CallbackInfo ci) {
        if (ClientAuthState.isInteractionLocked()) {
            Input self = (Input) (Object) this;
            self.movementForward = 0f;
            self.movementSideways = 0f;
            self.jumping = false;
            self.sneaking = false;
        }
    }
}
