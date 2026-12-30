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
 * task-99: early duplicate-login gate, before vanilla {@code ServerLoginNetworkHandler.acceptPlayer}
 * calls {@code PlayerManager.createPlayer(profile)}. Vanilla then kicks the EXISTING session with
 * {@code multiplayer.disconnect.duplicate_login} (and only later PlayerManager.onPlayerConnect
 * runs our task-77 HEAD guard); we must instead reject ONLY the new connection and leave the
 * existing session (void-locked or authenticated) untouched. Matches same UUID or the same
 * case-insensitive username; normal reconnects and dormant online-mode/LAN setups are unaffected.
 *
 * <p>Fields are shadowed with the target's 1.17.1 visibility (package-private server/profile,
 * public connection).</p>
 */
@Mixin(ServerLoginNetworkHandler.class)
public abstract class ServerLoginNetworkHandlerMixin {
    @Shadow
    @Final
    MinecraftServer server;

    @Shadow
    @Final
    public ClientConnection connection;

    @Shadow
    GameProfile profile;

    @Inject(method = "acceptPlayer", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateBeforeAccept(CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && s.rejectDuplicateLogin(this.connection, this.profile, this.server)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let the anti-duplicate guard break normal login
        }
    }
}
