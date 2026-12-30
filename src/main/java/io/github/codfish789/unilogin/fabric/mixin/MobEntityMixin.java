package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.ProtectionManager;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cancels {@link MobEntity#setTarget(LivingEntity)} when targeting a locked (unauthenticated)
 * player and {@code protection.mobTargetImmunity} is enabled.
 */
@Mixin(MobEntity.class)
public abstract class MobEntityMixin {
    @Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedPlayerTarget(LivingEntity target, CallbackInfo ci) {
        try {
            if (target instanceof ServerPlayerEntity && ProtectionManager.isLocked((ServerPlayerEntity) target)
                    && ProtectionManager.mobTargetImmunityEnabled()) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let the target guard break vanilla mob AI
        }
    }
}
