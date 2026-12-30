package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.ProtectionManager;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Fabric API has no ALLOW_DAMAGE event on this version. */
@Mixin(ServerPlayerEntity.class)
public abstract class ServerPlayerEntityMixin {
    @Inject(method = "damage", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockDamage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if (!ProtectionManager.allowDamage((ServerPlayerEntity) (Object) this)) {
            cir.setReturnValue(false);
        }
    }
}
