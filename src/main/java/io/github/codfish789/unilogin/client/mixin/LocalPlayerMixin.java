package io.github.codfish789.unilogin.client.mixin;

import io.github.codfish789.unilogin.client.ClientBootstrap;

import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-79: local movement freeze for locked (unauthenticated) sessions in the 2b2t-style default
 * void waiting room.
 *
 * <p>While {@link ClientBootstrap#isInteractionLocked()} (Challenge accepted, not yet
 * authenticated), {@link LocalPlayer#aiStep()} is cancelled at HEAD after clearing all movement
 * input and velocity. W/A/S/D, space, shift, sprint, flying, elytra, knockback and vehicle
 * movement therefore produce zero local displacement; the camera/mouse turn is handled outside
 * {@code aiStep} (MouseHandler → turn), and GUI/chat/screen input is untouched, so looking around,
 * typing in the login screen and using chat commands keep working. After authentication the lock
 * clears immediately and normal movement resumes.</p>
 *
 * <p>Vanilla/no-mod clients (which never load this mixin) are frozen by the server: position-
 * changing movement packets are cancelled and immediately answered with a teleport back to the
 * anchor (no throttle, look preserved), enforced again every tick.</p>
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
    @Inject(method = "aiStep", at = @At("HEAD"), cancellable = true)
    private void unilogin$freezeMovementWhileLocked(CallbackInfo ci) {
        if (!ClientBootstrap.isInteractionLocked()) {
            return;
        }
        try {
            LocalPlayer self = (LocalPlayer) (Object) this;
            Input in = self.input;
            if (in != null) {
                in.leftImpulse = 0.0f;
                in.forwardImpulse = 0.0f;
                in.up = false;
                in.down = false;
                in.left = false;
                in.right = false;
                in.jumping = false;
                in.shiftKeyDown = false;
            }
            self.setDeltaMovement(0.0, 0.0, 0.0);
            self.resetFallDistance();
            self.setSprinting(false);
            self.setShiftKeyDown(false);
        } catch (Throwable ignored) {
            // best effort; the server still snaps any position change back immediately
        }
        ci.cancel();
    }
}
