package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Damage immunity for locked (unauthenticated) players. Fabric API 0.77.0+1.18.2 has no
 * ServerLivingEntityEvents.ALLOW_DAMAGE hook, so the same guarantee is enforced here at the head of
 * ServerPlayerEntity#damage: while the session is locked, every damage source is refused (the
 * player's health/hunger/air are also continuously reset by ProtectionManager).
 */
@Mixin(ServerPlayerEntity.class)
public abstract class ServerPlayerEntityMixin {
    @Inject(method = "damage", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockDamage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && s.isLockedPlayer((ServerPlayerEntity) (Object) this)) {
                cir.setReturnValue(false);
            }
        } catch (Throwable ignored) {
            // never let a protection fault break vanilla damage handling
        }
    }
}
