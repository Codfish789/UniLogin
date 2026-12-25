package io.github.codfish789.unilogin.mixin.client;

import io.github.codfish789.unilogin.client.ClientRuntime;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.input.KeyboardInput;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Local movement input lock, applied <b>after</b> the keyboard was sampled: 1.13.2 yarn
 * {@code KeyboardInput.tick()} reads the WASD/jump/sneak/sprint keys into
 * {@code Input.movementForward/movementSideways/jumping/sneaking/pressing*} fields. Injecting at
 * TAIL of that override (which is dispatched from {@code ClientPlayerEntity.tick()}) zeroes the
 * fields again before the tick's movement code consumes them; {@code ClientPlayerEntityMixin}
 * re-applies the same lock at tickMovement HEAD and the client tick zeroes velocity as well.
 * Mouse look (yaw/pitch) is never modified. Vanilla clients without this mod rely on the
 * server-side anchor pull-back.
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void unilogin$afterKeyboardTick(CallbackInfo ci) {
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && mc.player != null) {
                ClientRuntime.enforceMovementLock(mc.player);
            }
        } catch (Throwable ignored) {
            // never break the client tick
        }
    }
}
