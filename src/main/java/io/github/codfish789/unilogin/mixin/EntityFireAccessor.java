package io.github.codfish789.unilogin.mixin;

import net.minecraft.entity.Entity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Entity.class)
public interface EntityFireAccessor {
    @Accessor("fireTicks")
    int unilogin$getFireTicks();

    @Accessor("fireTicks")
    void unilogin$setFireTicks(int value);
}
