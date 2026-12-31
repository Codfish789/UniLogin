package io.github.codfish789.unilogin.mixin.client;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 1.21.11 accessor for {@code ClientInput.moveVector} (protected in Mojang 1.21.11). The local
 * movement-lock mixin zeroes the vector after {@code ClientInput.tick()} (KeyboardInput refills it
 * from the held key bindings) so {@code LocalPlayer.aiStep} sees a neutral input.
 */
@Mixin(ClientInput.class)
public interface ClientInputAccessor {
    @Accessor("moveVector")
    void unilogin$setMoveVector(Vec2 moveVector);
}
