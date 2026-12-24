package io.github.codfish789.unilogin.mixin.client;

import io.github.codfish789.unilogin.client.ClientBootstrap;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * UX_STANDARD §4 client-side ghost protection: second layer on the client interaction manager
 * ({@link MultiPlayerGameMode}, NeoForge 1.21.1 official Mojang names). While
 * {@link ClientBootstrap#isInteractionLocked()} is true, every local block/entity interaction entry
 * point returns immediately (FAIL / false / no-op) without prediction or sending packets:
 * block breaking (start/continue/stop/destroy), item use and placement (useItem/useItemOn) and
 * entity interaction/attack (attack/interact/interactAt). Server-side cancellation and block
 * resync remain as defence in depth.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockStartDestroyBlock(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (ClientBootstrap.isInteractionLocked()) {
            cir.setReturnValue(false);
            cir.cancel();
        }
    }

    @Inject(method = "stopDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockStopDestroyBlock(CallbackInfo ci) {
        if (ClientBootstrap.isInteractionLocked()) {
            ci.cancel();
        }
    }

    @Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockContinueDestroyBlock(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (ClientBootstrap.isInteractionLocked()) {
            cir.setReturnValue(false);
            cir.cancel();
        }
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockDestroyBlock(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (ClientBootstrap.isInteractionLocked()) {
            cir.setReturnValue(false);
            cir.cancel();
        }
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockUseItemOn(LocalPlayer player, InteractionHand hand, BlockHitResult hitResult,
                                        CallbackInfoReturnable<InteractionResult> cir) {
        if (ClientBootstrap.isInteractionLocked()) {
            cir.setReturnValue(InteractionResult.FAIL);
            cir.cancel();
        }
    }

    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockUseItem(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (ClientBootstrap.isInteractionLocked()) {
            cir.setReturnValue(InteractionResult.FAIL);
            cir.cancel();
        }
    }

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockAttack(Player player, Entity target, CallbackInfo ci) {
        if (ClientBootstrap.isInteractionLocked()) {
            ci.cancel();
        }
    }

    @Inject(method = "interact", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockInteract(Player player, Entity target, InteractionHand hand,
                                       CallbackInfoReturnable<InteractionResult> cir) {
        if (ClientBootstrap.isInteractionLocked()) {
            cir.setReturnValue(InteractionResult.FAIL);
            cir.cancel();
        }
    }

    @Inject(method = "interactAt", at = @At("HEAD"), cancellable = true)
    private void unilogin$lockInteractAt(Player player, Entity target, EntityHitResult hitResult, InteractionHand hand,
                                         CallbackInfoReturnable<InteractionResult> cir) {
        if (ClientBootstrap.isInteractionLocked()) {
            cir.setReturnValue(InteractionResult.FAIL);
            cir.cancel();
        }
    }
}
