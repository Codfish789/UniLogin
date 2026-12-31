package io.github.codfish789.unilogin.fabric.client.mixin;

import net.minecraft.client.input.Input;
import net.minecraft.util.math.Vec2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 1.21.11 accessor for {@code Input.movementVector} (protected in Yarn 1.21.11). The client
 * movement-lock mixin zeroes this vector after {@code Input.tick()} so {@code getMovementInput()},
 * {@code hasForwardMovement()} and {@code tickMovementInput()} observe a neutral input.
 */
@Mixin(Input.class)
public interface InputAccessor {
    @Accessor("movementVector")
    void unilogin$setMovementVector(Vec2f movementVector);
}
