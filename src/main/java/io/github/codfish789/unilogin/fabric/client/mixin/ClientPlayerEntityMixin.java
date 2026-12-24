package io.github.codfish789.unilogin.fabric.client.mixin;

import io.github.codfish789.unilogin.fabric.client.ClientAuthState;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client-side movement freeze for unauthenticated players (P0 2026-12-25, 2b2t-style wait lobby).
 *
 * <p>While this connection has accepted a UniLogin Challenge but is not yet authenticated, the
 * local player's movement tick ({@code tickMovement}) is cancelled so no walking, sprinting,
 * jumping, flying, gravity, knockback or teleport prediction is simulated client-side. Mouse look
 * and camera rotation are handled outside {@code tickMovement} and stay fully functional, so the
 * player can look around in the void while being unable to move. The server independently freezes
 * the position (immediate correction, see {@code ProtectionManager}/{@code UniLoginServer}), so
 * this is defence in depth. Singleplayer, other servers, authenticated/exempt sessions and
 * incompatible protocol fallbacks never accept a Challenge and are never locked.
 */
@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerEntityMixin {
    @Inject(method = "tickMovement", at = @At("HEAD"), cancellable = true)
    private void unilogin$freezeMovement(CallbackInfo ci) {
        if (ClientAuthState.isInteractionLocked()) {
            ci.cancel();
        }
    }
}
