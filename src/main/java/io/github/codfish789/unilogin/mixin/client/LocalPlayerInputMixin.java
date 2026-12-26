package io.github.codfish789.unilogin.mixin.client;

import io.github.codfish789.unilogin.client.ClientBootstrap;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-73/84 (1.21.11 NeoForge): local movement freeze for locked (unauthenticated) sessions.
 *
 * <p>While {@link ClientBootstrap#isInteractionLocked()} (Challenge accepted, not yet
 * authenticated), clear every movement input and the player's velocity so W/A/S/D, jump, sneak,
 * sprint and flying produce no local displacement. Mouse look is intentionally untouched; screen
 * input (login GUI, chat, commands) does not go through player movement input, so GUI typing /
 * chat / commands keep working. The server independently snaps any position-changing packet back
 * on every move packet and every tick, so vanilla/no-mod clients (which never load this mixin)
 * are frozen by the server too.</p>
 *
 * <p><b>1.21.11 ordering:</b> {@code LocalPlayer.aiStep()} calls {@code ClientInput.tick()} itself
 * (line 777 in the 1.21.11 source); the runtime {@code KeyboardInput.tick()} re-samples the
 * still-held key bindings and rebuilds {@code input.keyPresses} (an {@code Input} record) and
 * {@code input.moveVector} at that point. A HEAD-only clear would be overwritten before movement
 * reads the input (the exact bug found on 1.20.1 Fabric and fixed again in 1.21.11 Fabric). We
 * therefore clear (a) at HEAD for any pre-tick residual, (b) immediately AFTER the
 * {@code ClientInput.tick()} invocation, before the movement code consumes the input, and (c) at
 * TAIL so no velocity / sprinting state survives into the client movement packet. Both the
 * {@code Input} record and the protected {@code Vec2 moveVector} (via
 * {@link ClientInputAccessor}) are zeroed.</p>
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerInputMixin {
    @Shadow
    public ClientInput input;

    private static final Input UNILOGIN_NO_INPUT = new Input(false, false, false, false, false, false, false);

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void unilogin$freezeMovementAtHead(CallbackInfo ci) {
        unilogin$freezeMovementIfLocked();
    }

    /**
     * Critical injection point: right after ClientInput.tick() has re-sampled the keyboard and
     * rebuilt keyPresses/moveVector, before the movement calculation consumes them.
     */
    @Inject(method = "aiStep",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/ClientInput;tick()V", shift = At.Shift.AFTER))
    private void unilogin$freezeMovementAfterInputTick(CallbackInfo ci) {
        unilogin$freezeMovementIfLocked();
    }

    /** Belt-and-suspenders: clear any auto-jump/velocity state set later in aiStep(). */
    @Inject(method = "aiStep", at = @At("TAIL"))
    private void unilogin$freezeMovementAtTail(CallbackInfo ci) {
        unilogin$freezeMovementIfLocked();
    }

    private void unilogin$freezeMovementIfLocked() {
        if (!ClientBootstrap.isInteractionLocked()) {
            return;
        }
        try {
            LocalPlayer self = (LocalPlayer) (Object) this;
            if (this.input != null) {
                this.input.keyPresses = UNILOGIN_NO_INPUT;
                ((ClientInputAccessor) (Object) this.input).unilogin$setMoveVector(Vec2.ZERO);
            }
            self.setDeltaMovement(Vec3.ZERO);
            self.resetFallDistance();
            if (self.isSprinting()) {
                self.setSprinting(false);
            }
        } catch (Throwable ignored) {
            // best-effort; the server still snaps any position change back every tick
        }
    }
}
