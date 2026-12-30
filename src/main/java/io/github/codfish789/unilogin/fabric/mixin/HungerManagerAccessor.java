package io.github.codfish789.unilogin.fabric.mixin;

import net.minecraft.entity.player.HungerManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The public setter is client-only on 1.16.5. */
@Mixin(HungerManager.class)
public interface HungerManagerAccessor {
    @Accessor("foodSaturationLevel")
    void unilogin$setSaturation(float value);
}
