package io.github.codfish789.unilogin.neoforge.mixin;

import io.github.codfish789.unilogin.neoforge.UniLoginServer;
import net.minecraft.network.Connection;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anti-impersonation: reject a new connection when the same account (UUID or case-insensitive
 * username) is already online, BEFORE vanilla kicks the existing player. The existing session is
 * never disturbed.
 */
@Mixin(PlayerList.class)
public abstract class PlayerManagerMixin {
    @Inject(method = "placeNewPlayer", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicate(Connection connection, ServerPlayer player,
                                          CommonListenerCookie clientData, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && s.rejectDuplicateConnection(connection, player)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never break vanilla login on a guard error
        }
    }

    /**
     * H-06: register the initial locked session right before vanilla's updateEntireScoreboard,
     * broadcastSystemMessage, teleport, Tab list, world/chunk sync, bossbars, and resumeFlushing()
     * so pre-void and locked-info outbound filters are active before any join-time world/tab leak.
     */
    @Inject(method = "placeNewPlayer",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/players/PlayerList;updateEntireScoreboard(Lnet/minecraft/server/ServerScoreboard;Lnet/minecraft/server/level/ServerPlayer;)V"))
    private void unilogin$armPreJoinLock(Connection connection, ServerPlayer player,
                                         CommonListenerCookie clientData, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null) {
                s.onPreJoinLock(player);
            }
        } catch (Throwable ignored) {
            // never break vanilla join on pre-lock error; onJoin fallback still locks
        }
    }
}
