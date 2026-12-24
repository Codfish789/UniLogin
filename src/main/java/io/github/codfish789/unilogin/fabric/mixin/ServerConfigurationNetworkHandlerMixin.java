package io.github.codfish789.unilogin.fabric.mixin;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.packet.c2s.config.ReadyC2SPacket;
import net.minecraft.server.network.ServerCommonNetworkHandler;
import net.minecraft.server.network.ServerConfigurationNetworkHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.21.1 adaptation of the 1.20.1-Fabric task-81 P1 duplicate-login guard.
 *
 * <p>In 1.21.1 the login handler no longer calls {@code PlayerManager.createPlayer}; the
 * configuration handler's {@code onReady(ReadyC2SPacket)} performs the vanilla
 * {@code getPlayer(uuid) != null -> disconnect(DUPLICATE_LOGIN_TEXT)} check and then calls
 * {@code createPlayer} + {@code onPlayerConnect}. Intercepting {@code onReady} at HEAD rejects
 * only the NEW connection with the localized already-online message before vanilla can disconnect
 * the existing session (void-locked or authenticated), matching UUID or case-insensitive name.
 * The {@code PlayerManager.onPlayerConnect} guard remains as a second layer; normal reconnects,
 * dormant online-mode and LAN-without-auth setups are unaffected.</p>
 */
@Mixin(ServerConfigurationNetworkHandler.class)
public abstract class ServerConfigurationNetworkHandlerMixin {
    @Shadow
    @Final
    private GameProfile profile;

    @Inject(method = "onReady", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateBeforeAccept(ReadyC2SPacket packet, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            // 1.21.1: server/connection are inherited fields (not shadowable in a subclass mixin);
            // rejectDuplicateLogin resolves the running server itself and we disconnect via the
            // public ServerCommonNetworkHandler.disconnect(Text) API — replicating vanilla's
            // duplicate_login path but only for the NEW connection, before createPlayer runs.
            if (s != null && s.rejectDuplicateLogin(null, this.profile, s.getServer())) {
                try {
                    ((ServerCommonNetworkHandler) (Object) this).disconnect(s.duplicateLoginMessage());
                } catch (Throwable ignored) {
                    // audit/old session already handled; never break normal login handling
                }
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let the anti-duplicate guard break normal login
        }
    }
}
