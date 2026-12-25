package io.github.codfish789.unilogin.fabric.mixin;

import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.packet.c2s.login.LoginHelloC2SPacket;
import net.minecraft.server.network.ServerLoginNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.20.6 duplicate-login guard (task-81 P1 equivalent).
 *
 * <p>In 1.20.6 vanilla {@code ServerLoginNetworkHandler.tickVerify} calls
 * {@code PlayerManager.disconnectDuplicateLogins(profile)}, which kicks the EXISTING session long
 * before the configuration handler / {@code onPlayerConnect} runs. Intercept the login hello at
 * HEAD, before verification starts: if an online player has the same (case-insensitive) name or
 * the same UUID, disconnect only the NEW connection with the localized already-online text and
 * cancel the hello. The existing session (void-locked or authenticated) is never touched.
 * {@code ServerConfigurationNetworkHandlerMixin.onReady} remains a second layer (e.g. UUID match
 * with a different name in online mode), and dormant online-mode/LAN-without-auth setups are
 * unaffected.</p>
 */
@Mixin(ServerLoginNetworkHandler.class)
public abstract class ServerLoginNetworkHandlerMixin {
    @Inject(method = "onHello", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateAtHello(LoginHelloC2SPacket packet, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && packet != null
                    && s.rejectDuplicateLoginIdentity(packet.name(), packet.profileId())) {
                try {
                    ((ServerLoginNetworkHandler) (Object) this).disconnect(s.duplicateLoginMessage());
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
