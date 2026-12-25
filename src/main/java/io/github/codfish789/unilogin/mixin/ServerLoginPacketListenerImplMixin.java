package io.github.codfish789.unilogin.mixin;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.core.LoginGuard;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anti-impersonation (RUNTIME.md §4.1): refuse a duplicate login in the login phase, before login
 * success, before any Play-phase packet and before vanilla {@code disconnectAllPlayersWithProfile}
 * could kick the existing online session. The new connection gets the localized alreadyOnline
 * message; the existing session is never disturbed. See {@link LoginGuard#rejectDuplicateLogin}.
 *
 * <p>NeoForge 20.4.253 runs official Mojang names at runtime, so no refmap is required.</p>
 */
@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class ServerLoginPacketListenerImplMixin {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    @Inject(method = "verifyLoginAndFinishConnectionSetup", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateLogin(GameProfile profile, CallbackInfo ci) {
        try {
            ServerLoginPacketListenerImpl self = (ServerLoginPacketListenerImpl) (Object) this;
            if (LoginGuard.rejectDuplicateLogin(self, profile)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // LoginGuard already logs; never let a guard fault break vanilla login.
            LOG.error("UniLogin login guard mixin failed: {}", t.getClass().getName());
        }
    }
}
