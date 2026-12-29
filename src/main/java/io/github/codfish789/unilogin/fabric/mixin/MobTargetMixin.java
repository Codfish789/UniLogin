package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.ProtectionManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * M-11: Fabric parity for mob-target immunity — prevents mobs from acquiring an unauthenticated
 * locked player as a target when {@code protection.mobTargetImmunity} is enabled.
 */
@Mixin(Mob.class)
public abstract class MobTargetMixin {
    @Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedTarget(LivingEntity target, CallbackInfo ci) {
        if (!ProtectionManager.allowMobTarget(target)) {
            ci.cancel();
        }
    }
}
