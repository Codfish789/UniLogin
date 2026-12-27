package io.github.codfish789.unilogin.fabric.client.mixin;

import io.github.codfish789.unilogin.fabric.client.ClientAuthState;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Second client-side interaction-lock layer (task-36): the interaction manager is the single point
 * where local attack/break/place/use prediction and the corresponding C2S packets originate. While
 * the client is on a UniLogin server awaiting authentication it refuses every local interaction
 * here as well (covers non-keyboard callers such as other mods and the real-client E2E harness that
 * drive {@code interactionManager} directly; {@link MinecraftClientMixin} additionally cancels the
 * input-triggered entry points). Returns false / ActionResult.FAIL without touching the client
 * world or sending any packet. After authentication (or for exempt/auto-login/singleplayer/other
 * servers) the lock is off and normal behaviour is unchanged.
 */
@Mixin(ClientPlayerInteractionManager.class)
public abstract class ClientPlayerInteractionManagerMixin {
    private static boolean unilogin$locked() {
        return ClientAuthState.isInteractionLocked();
    }

    @Inject(method = "attackBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardAttackBlock(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "updateBlockBreakingProgress", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardUpdateBreaking(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "breakBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardBreakBlock(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "interactBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardInteractBlock(ClientPlayerEntity player, ClientWorld world, Hand hand,
                                             BlockHitResult hitResult,
                                             CallbackInfoReturnable<ActionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(ActionResult.FAIL);
        }
    }

    @Inject(method = "interactItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardInteractItem(PlayerEntity player, World world, Hand hand,
                                            CallbackInfoReturnable<ActionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(ActionResult.FAIL);
        }
    }

    @Inject(method = "attackEntity", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardAttackEntity(PlayerEntity player, Entity target, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "interactEntity", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardInteractEntity(PlayerEntity player, Entity entity, Hand hand,
                                              CallbackInfoReturnable<ActionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(ActionResult.FAIL);
        }
    }

    @Inject(method = "interactEntityAtLocation", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardInteractEntityAt(PlayerEntity player, Entity entity, EntityHitResult hitResult,
                                                Hand hand, CallbackInfoReturnable<ActionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(ActionResult.FAIL);
        }
    }
}
