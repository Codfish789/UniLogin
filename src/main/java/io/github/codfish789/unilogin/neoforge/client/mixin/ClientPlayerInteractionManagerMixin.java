package io.github.codfish789.unilogin.neoforge.client.mixin;

import io.github.codfish789.unilogin.neoforge.client.ClientAuthState;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
 * drive {@code gameMode} directly; {@link MinecraftClientMixin} additionally cancels the
 * input-triggered entry points). Returns false / InteractionResult.FAIL without touching the
 * client world or sending any packet. After authentication (or for exempt/auto-login/singleplayer/
 * other servers) the lock is off and normal behaviour is unchanged.
 *
 * <p>26.4.1 Mojang method names: startDestroyBlock / continueDestroyBlock / destroyBlock /
 * useItemOn / useItem / attack / interact (the old per-location interactEntityAtLocation was merged
 * into interact(Player, Entity, EntityHitResult, InteractionHand)).</p>
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class ClientPlayerInteractionManagerMixin {
    private static boolean unilogin$locked() {
        return ClientAuthState.isInteractionLocked();
    }

    @Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardAttackBlock(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardUpdateBreaking(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardBreakBlock(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardInteractBlock(LocalPlayer player, InteractionHand hand, BlockHitResult hitResult,
                                             CallbackInfoReturnable<InteractionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardInteractItem(Player player, InteractionHand hand,
                                            CallbackInfoReturnable<InteractionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardAttackEntity(Player player, Entity target, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "interact", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardInteractEntity(Player player, Entity entity, EntityHitResult hitResult,
                                              InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }
}
