package io.github.codfish789.unilogin.mixin.server;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.core.AuthManager;
import io.github.codfish789.unilogin.core.UniLoginRuntime;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * task-81: reject duplicate logins (same UUID OR case-insensitive name) at login verification,
 * BEFORE vanilla 1.21.1 {@code PlayerList.disconnectAllPlayersWithProfile} / {@code placeNewPlayer}
 * kicks the existing session. Only the new connection is disconnected; the old session (locked in
 * the void or authenticated) stays untouched and usable. {@code PlayerListMixin} remains as a
 * second guard for any path that still reaches player placement.
 *
 * <p>Vanilla calls {@code verifyLoginAndFinishConnectionSetup} from {@code tick()} while the login
 * listener is in VERIFYING state (offline mode: right after hello); cancelling the call and
 * disconnecting the new connection closes it before the old player is ever touched.</p>
 */
@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class ServerLoginPacketListenerImplMixin {
    @Inject(method = "verifyLoginAndFinishConnectionSetup", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateLogin(GameProfile profile, CallbackInfo ci) {
        try {
            AuthManager auth = UniLoginRuntime.auth();
            if (auth != null && profile != null && auth.rejectDuplicateLoginProfile(profile)) {
                ((ServerLoginPacketListenerImpl) (Object) this).disconnect(
                        Component.translatable("multiplayer.disconnect.duplicate_login"));
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never break vanilla login on a guard error
        }
    }
}
