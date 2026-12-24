package io.github.codfish789.unilogin.client.mixin;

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
 * Second client-side interaction-lock layer (UX standard §4): {@code MultiPlayerGameMode} is the
 * single point where local attack/break/place/use prediction and the corresponding C2S packets
 * originate. While awaiting authentication every local interaction is refused here as well
 * (covers non-keyboard callers such as other mods or test harnesses that call the interaction
 * manager directly). Returns false / InteractionResult.FAIL without touching the client world or
 * sending a packet. After authentication (or for exempt/auto-login/singleplayer/other servers) the
 * lock is off and behaviour is unchanged.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    private static boolean unilogin$locked() {
        return ClientBootstrap.isInteractionLocked();
    }

    @Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardStartDestroyBlock(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardContinueDestroyBlock(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardDestroyBlock(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "stopDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardStopDestroyBlock(CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardUseItemOn(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                         CallbackInfoReturnable<InteractionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardUseItem(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardAttack(Player player, Entity target, CallbackInfo ci) {
        if (unilogin$locked()) {
            ci.cancel();
        }
    }

    @Inject(method = "interact", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardInteract(Player player, Entity entity, InteractionHand hand,
                                        CallbackInfoReturnable<InteractionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(method = "interactAt", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardInteractAt(Player player, Entity entity, EntityHitResult hit, InteractionHand hand,
                                          CallbackInfoReturnable<InteractionResult> cir) {
        if (unilogin$locked()) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }
}
