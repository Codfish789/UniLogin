package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.core.isolation.ProtectionPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.ServerPlayerEntity;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hostile mobs must never acquire a locked (unauthenticated) player as attack target
 * (task-158 P1 fix; same intent as the 1.13.2-Forge target-clearing). {@code MobEntity.setTarget}
 * is cancelled when the target is a locked server player; the tick sweep in
 * {@code UniLoginTicker} additionally clears any target/attacker fields that were set anyway.
 */
@Mixin(MobEntity.class)
public abstract class MobEntityMixin {
    private static final Logger unilogin$LOG = LogManager.getLogger("UniLogin");
    private static volatile long unilogin$lastLogAt;

    @Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedTarget(LivingEntity target, CallbackInfo ci) {
        try {
            if (!(target instanceof ServerPlayerEntity)) {
                return;
            }
            AuthManager rm = UniLoginFabric.runtime();
            if (rm != null && rm.config().protection.mobTargetImmunity
                    && ProtectionPolicy.blocksMobTarget(rm.isLocked(target.getUuid()), true)) {
                ci.cancel();
                long now = System.currentTimeMillis();
                if (now - unilogin$lastLogAt > 2000L) {
                    unilogin$lastLogAt = now;
                    try {
                        unilogin$LOG.info("UniLogin blocked mob target: {} may not target locked player {}",
                                ((MobEntity) (Object) this).getName().getString(), ((ServerPlayerEntity) target).getGameProfile().getName());
                    } catch (Throwable ignored) {
                        // logging only
                    }
                }
            }
        } catch (Throwable ignored) {
            // never break mob AI
        }
    }
}
