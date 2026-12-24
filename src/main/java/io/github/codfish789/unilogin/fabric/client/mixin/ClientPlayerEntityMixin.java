package io.github.codfish789.unilogin.fabric.client.mixin;

import io.github.codfish789.unilogin.fabric.client.ClientAuthState;
import net.minecraft.client.input.Input;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-77 / UX 2026-12-25: local movement freeze for locked (unauthenticated) sessions, matching
 * the 2b2t-style void waiting room.
 *
 * <p>While {@link ClientAuthState#isInteractionLocked()} (Challenge accepted, not yet
 * authenticated), clear every movement input and the player's velocity each tick before the
 * vanilla movement code runs: W/A/S/D, space/jump, shift/sneak, sprinting and flying (including
 * spectator / creative flight) produce no local displacement. Mouse look (yaw/pitch handling) is
 * intentionally untouched, and screen input (LoginScreen, chat, commands) does not go through
 * player movement input, so GUI typing / chat / commands keep working. The server independently
 * snaps any position-changing packet back every tick with no throttle, so vanilla/no-mod clients
 * (which never load this mixin) are frozen by the server as well.</p>
 *
 * <p>After authentication the lock clears immediately and normal movement resumes; targeting,
 * attacking and interaction locks remain in their existing mixins.</p>
 */
@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerEntityMixin {
    @Shadow
    public Input input;

    @Inject(method = "tickMovement", at = @At("HEAD"))
    private void unilogin$freezeMovementWhileLocked(CallbackInfo ci) {
        if (!ClientAuthState.isInteractionLocked()) {
            return;
        }
        try {
            ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
            Input in = this.input;
            if (in != null) {
                in.movementForward = 0.0f;
                in.movementSideways = 0.0f;
                in.pressingForward = false;
                in.pressingBack = false;
                in.pressingLeft = false;
                in.pressingRight = false;
                in.jumping = false;
                in.sneaking = false;
            }
            // No residual velocity from knockback / prior motion / flight; stay on the spot.
            self.setVelocity(0.0, 0.0, 0.0);
            self.fallDistance = 0.0f;
            // Do not sneak-edit / sprint while locked (movement keys and shift are frozen).
            if (self.isSneaking()) {
                self.setSneaking(false);
            }
            if (self.isSprinting()) {
                self.setSprinting(false);
            }
        } catch (Throwable ignored) {
            // best-effort; the server still snaps any position change back every tick
        }
    }
}
