package io.github.codfish789.unilogin.mixin;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.core.isolation.ProtectionPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.ServerPlayerEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Locked-player damage immunity (task-158 P1 fix). Every damage path for a server player goes
 * through {@code ServerPlayerEntity.damage(DamageSource, float)}; while the player is locked
 * (unauthenticated) the call is cancelled and returns false. Out-of-world damage
 * ({@code DamageSource.OUT_OF_WORLD}, used by vanilla {@code /kill}) is deliberately allowed so
 * admin kill → respawn (onRespawn anchor re-capture, death-message hiding) keeps working.
 * Once authenticated / for exempt sessions nothing is cancelled (normal vanilla damage).
 */
@Mixin(ServerPlayerEntity.class)
public abstract class ServerPlayerEntityMixin {
    @Inject(method = "damage", at = @At("HEAD"), cancellable = true)
    private void unilogin$cancelLockedDamage(DamageSource source, float amount,
                                             CallbackInfoReturnable<Boolean> cir) {
        try {
            ServerPlayerEntity self = (ServerPlayerEntity) (Object) this;
            AuthManager rm = UniLoginFabric.runtime();
            if (rm == null || !rm.config().protection.damageImmunity || !rm.isLocked(self.getUuid())) {
                return;
            }
            boolean outOfWorld = source != null && source.isOutOfWorld();
            if (ProtectionPolicy.cancelsDamage(true, outOfWorld)) {
                cir.setReturnValue(false);
            }
        } catch (Throwable ignored) {
            // never break the damage pipeline
        }
    }
}
