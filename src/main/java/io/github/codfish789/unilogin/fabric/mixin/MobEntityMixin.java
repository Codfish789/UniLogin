package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.ProtectionManager;
import io.github.codfish789.unilogin.fabric.UniLoginFabric;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-139: Fabric mob-target protection for locked (unauthenticated) players.
 *
 * <p>Forge has a cancelable {@code LivingChangeTargetEvent}; Fabric has no equivalent event.
 * This mixin cancels {@link MobEntity#setTarget(LivingEntity)} when the new target is a locked
 * player and {@code protection.mobTargetImmunity} (default true) is enabled - the standard
 * {@code ActiveTargetGoal} path used by zombies/skeletons/etc. Existing targets and brain-based
 * assignments (piglin/zoglin and other Brain mobs use {@code MemoryModuleType.ATTACK_TARGET}
 * without calling setTarget) are cleared by {@code ProtectionManager.clearMobTargetsForLocked}
 * on lock/relock and swept every 8 ticks. Damage immunity remains independently enforced by
 * {@code ServerLivingEntityEvents.ALLOW_DAMAGE}. Authentication simply stops blocking new targets;
 * no state needs restoring.</p>
 */
@Mixin(MobEntity.class)
public abstract class MobEntityMixin {
    @Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
    private void unilogin$blockLockedPlayerTarget(LivingEntity target, CallbackInfo ci) {
        try {
            if (target instanceof ServerPlayerEntity sp && ProtectionManager.isLocked(sp)
                    && ProtectionManager.mobTargetImmunityEnabled()) {
                ci.cancel();
                if (Boolean.getBoolean("unilogin.debug.mobs")) {
                    UniLoginFabric.LOGGER.info("[UniLogin][diag][mob] blocked setTarget for locked {}",
                            sp.getName().getString());
                }
            }
        } catch (Throwable ignored) {
            // never let the target guard break vanilla mob AI
        }
    }
}
