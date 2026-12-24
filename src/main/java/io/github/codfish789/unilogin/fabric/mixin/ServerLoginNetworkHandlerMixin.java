package io.github.codfish789.unilogin.fabric.mixin;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.ClientConnection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginNetworkHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-81 P1: vanilla 1.16.5 {@code PlayerManager.createPlayer(GameProfile)} (called from
 * {@code ServerLoginNetworkHandler.acceptPlayer}) disconnects an already-online player with
 * {@code multiplayer.disconnect.duplicate_login} BEFORE our {@code PlayerManager.onPlayerConnect}
 * HEAD guard could run. That let a new connection with the exact same username take over the old
 * session. Intercept {@code acceptPlayer()} at HEAD — before {@code createPlayer} is reached — and
 * reject only the NEW connection with the localized already-online message, leaving the existing
 * session (void-locked or authenticated) untouched. Case-insensitive name and UUID matches are both
 * rejected; normal reconnects (old session already gone) and dormant online-mode/LAN setups are
 * unaffected.
 */
@Mixin(ServerLoginNetworkHandler.class)
public abstract class ServerLoginNetworkHandlerMixin {
    @Shadow
    @Final
    private MinecraftServer server;

    @Shadow
    @Final
    public ClientConnection connection;

    @Shadow
    private GameProfile profile;

    @Inject(method = "acceptPlayer", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateBeforeAccept(CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && s.rejectDuplicateLogin(this.connection, this.profile, this.server,
                    (ServerLoginNetworkHandler) (Object) this)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let the anti-duplicate guard break normal login
        }
    }
}
