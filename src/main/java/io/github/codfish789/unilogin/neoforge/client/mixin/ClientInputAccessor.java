package io.github.codfish789.unilogin.neoforge.client.mixin;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 26.4.1: {@code ClientInput.moveVector} is protected, so the local movement-freeze mixin needs an
 * accessor to zero it after {@code ClientInput.tick()} has re-sampled the held keys.
 */
@Mixin(ClientInput.class)
public interface ClientInputAccessor {
    @Accessor("moveVector")
    void unilogin$setMoveVector(Vec2 moveVector);
}
