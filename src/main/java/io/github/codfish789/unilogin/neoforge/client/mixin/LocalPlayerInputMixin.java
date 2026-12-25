package io.github.codfish789.unilogin.neoforge.client.mixin;

import io.github.codfish789.unilogin.neoforge.client.ClientAuthState;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-73/84+ 26.4.1: local movement freeze for locked (unauthenticated) sessions, matching the
 * 2b2t-style void waiting room.
 *
 * <p>While {@link ClientAuthState#isInteractionLocked()} (Challenge accepted, not yet
 * authenticated), clear the movement input ({@code keyPresses} and {@code moveVector}) and the
 * player's velocity so W/A/S/D, space/jump, shift/sneak, sprinting and flying produce no local
 * displacement. Mouse look (yaw/pitch) is intentionally untouched, and screen input (LoginScreen,
 * chat, commands) does not go through player movement input, so GUI typing / chat / commands keep
 * working. The server independently snaps any position-changing packet back every tick, so
 * vanilla/no-mod clients are frozen by the server as well.</p>
 *
 * <p><b>26.4.1 ordering:</b> {@code LocalPlayer.aiStep()} calls {@code ClientInput.tick()} itself
 * (bytecode offset 165), and {@code KeyboardInput.tick()} refills {@code keyPresses}/{@code
 * moveVector} from the still-held key bindings at that point. A HEAD-only clear would be
 * overwritten before {@code applyInput()} / travel read the input (the exact 1.20.1 real-client
 * bug: W held for 2s → client maxDev=0.34). Clear (a) at HEAD for residual input, (b) immediately
 * AFTER the {@code ClientInput.tick()} invocation — before the movement/travel code reads the
 * input, and (c) at TAIL so no velocity/auto-jump state survives into the movement packet.</p>
 *
 * <p>After authentication the lock clears immediately and normal movement resumes; attack and
 * interaction locks remain in their existing mixins.</p>
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerInputMixin {
    @Shadow
    public ClientInput input;

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void unilogin$freezeMovementAtHead(CallbackInfo ci) {
        unilogin$freezeMovementIfLocked();
    }

    /**
     * Critical injection point: right after ClientInput.tick has re-sampled the keyboard, before
     * applyInput()/travel consume the move vector and key presses.
     */
    @Inject(method = "aiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/ClientInput;tick()V", shift = At.Shift.AFTER))
    private void unilogin$freezeMovementAfterInputTick(CallbackInfo ci) {
        unilogin$freezeMovementIfLocked();
    }

    /** Belt-and-suspenders: clear any auto-jump/velocity state set later in aiStep. */
    @Inject(method = "aiStep", at = @At("TAIL"))
    private void unilogin$freezeMovementAtTail(CallbackInfo ci) {
        unilogin$freezeMovementIfLocked();
    }

    private void unilogin$freezeMovementIfLocked() {
        if (!ClientAuthState.isInteractionLocked()) {
            return;
        }
        try {
            LocalPlayer self = (LocalPlayer) (Object) this;
            ClientInput in = this.input;
            if (in != null) {
                in.keyPresses = Input.EMPTY;
                ((ClientInputAccessor) (Object) in).unilogin$setMoveVector(Vec2.ZERO);
            }
            // No residual velocity from knockback / prior motion / flight; stay on the spot.
            // 26.4.1: applyInput() copies the input into xxa/zza (LivingEntity fields); zero them as
            // well so a tick ordering where applyInput ran before aiStep cannot leave moved input.
            self.xxa = 0.0f;
            self.zza = 0.0f;
            self.setDeltaMovement(0.0, 0.0, 0.0);
            self.fallDistance = 0.0f;
            // Do not sneak-edit / sprint while locked (movement keys and shift are frozen).
            // 26.4.1: isSneaking/setSneaking were replaced by shift-key state (isShiftKeyDown/setShiftKeyDown).
            if (self.isShiftKeyDown()) {
                self.setShiftKeyDown(false);
            }
            if (self.isSprinting()) {
                self.setSprinting(false);
            }
        } catch (Throwable ignored) {
            // best-effort; the server still snaps any position change back every tick
        }
    }
}
