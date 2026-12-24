package io.github.codfish789.unilogin.fabric.client.mixin;

import io.github.codfish789.unilogin.fabric.client.ClientAuthState;
import net.minecraft.client.input.Input;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.Vec2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-73/84 (1.21.11): local movement freeze for locked (unauthenticated) sessions, matching the
 * 2b2t-style void waiting room.
 *
 * <p>While {@link ClientAuthState#isInteractionLocked()} (Challenge accepted, not yet
 * authenticated), clear every movement input and the player's velocity so W/A/S/D, space/jump,
 * shift/sneak, sprinting and flying (including spectator / creative flight) produce no local
 * displacement. Mouse look (yaw/pitch handling) is intentionally untouched, and screen input
 * (LoginScreen, chat, commands) does not go through player movement input, so GUI typing / chat /
 * commands keep working. The server independently snaps any position-changing packet back every
 * tick, so vanilla/no-mod clients (which never load this mixin) are frozen by the server as well.</p>
 *
 * <p><b>1.21.11 ordering:</b> {@code ClientPlayerEntity.tickMovement()} calls
 * {@code Input.tick()V} itself, and {@code KeyboardInput.tick()} re-samples the still-held key
 * bindings and recomputes {@code input.playerInput} + {@code input.movementVector} at that point.
 * A HEAD-only clear is therefore overwritten before {@code tickMovementInput()}/{@code travel()}
 * read the input. We clear (a) at HEAD for any pre-tick residual, (b) immediately AFTER the
 * {@code Input.tick()V} invocation — before {@code tickMovementInput()} and travel read the
 * input, and (c) at TAIL so no velocity / sprinting / sneaking state survives into the client
 * movement packet. 1.21.11's {@code Input} stores a {@code PlayerInput} record plus a
 * {@code Vec2f movementVector}; both are zeroed (the vector through a generated accessor mixin).</p>
 *
 * <p>After authentication the lock clears immediately and normal movement resumes; targeting,
 * attacking and interaction locks remain in their existing mixins.</p>
 */
@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerEntityMixin {
    @Shadow
    public Input input;

    private static final PlayerInput UNILOGIN_NO_INPUT = new PlayerInput(false, false, false, false, false, false, false);

    @Inject(method = "tickMovement", at = @At("HEAD"))
    private void unilogin$freezeMovementAtHead(CallbackInfo ci) {
        unilogin$freezeMovementIfLocked();
    }

    /**
     * Critical injection point: right after Input.tick() has re-sampled the keyboard and rebuilt
     * {@code playerInput}/{@code movementVector}, before tickMovementInput()/travel consume them.
     */
    @Inject(method = "tickMovement",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/input/Input;tick()V", shift = At.Shift.AFTER))
    private void unilogin$freezeMovementAfterInputTick(CallbackInfo ci) {
        unilogin$freezeMovementIfLocked();
    }

    /** Belt-and-suspenders: clear any auto-jump/velocity state set later in tickMovement(). */
    @Inject(method = "tickMovement", at = @At("TAIL"))
    private void unilogin$freezeMovementAtTail(CallbackInfo ci) {
        unilogin$freezeMovementIfLocked();
    }

    private void unilogin$freezeMovementIfLocked() {
        if (!ClientAuthState.isInteractionLocked()) {
            return;
        }
        try {
            ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
            Input in = this.input;
            if (in != null) {
                in.playerInput = UNILOGIN_NO_INPUT;
                ((InputAccessor) in).unilogin$setMovementVector(Vec2f.ZERO);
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
