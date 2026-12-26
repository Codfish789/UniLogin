package io.github.codfish789.unilogin.mixin.server;

import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-81 P1: anti-impersonation / duplicate-login guard BEFORE vanilla creates the player and
 * kicks an existing session. Only the new connection is rejected (localized already-online kick);
 * the old session (void-locked or authenticated) stays untouched. Also arms the pre-void outbound
 * filter for the joining player (task-76 P1-2: 0 overworld chunks/spawn/position before void).
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
    @Inject(method = "placeNewPlayer", at = @At("HEAD"), cancellable = true)
    private void unilogin$guardPlaceNewPlayer(Connection connection, ServerPlayer player, CommonListenerCookie cookie,
                                              CallbackInfo ci) {
        try {
            AuthManager auth = UniLoginRuntime.auth();
            if (auth != null && auth.onPlaceNewPlayer(player)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never break vanilla login on a guard error
        }
    }
}
