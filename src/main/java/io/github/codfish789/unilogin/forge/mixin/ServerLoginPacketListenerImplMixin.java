package io.github.codfish789.unilogin.forge.mixin;

import com.mojang.authlib.GameProfile;

import io.github.codfish789.unilogin.forge.ForgeLoginGuard;

import net.minecraft.server.network.ServerLoginPacketListenerImpl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anti-impersonation at the earliest stable login hook: {@code verifyLoginAndFinishConnectionSetup}
 * HEAD, before login success and before vanilla {@code PlayerList.disconnectAllPlayersWithProfile}
 * kicks existing players sharing the incoming UUID. The new login is refused; the existing online
 * session is never disturbed. See {@link ForgeLoginGuard#rejectDuplicateLogin}.
 */
@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class ServerLoginPacketListenerImplMixin {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    @Inject(method = "verifyLoginAndFinishConnectionSetup", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateLogin(GameProfile profile, CallbackInfo ci) {
        try {
            ServerLoginPacketListenerImpl self = (ServerLoginPacketListenerImpl) (Object) this;
            if (ForgeLoginGuard.rejectDuplicateLogin(self, profile)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // ForgeLoginGuard already logs; never let a guard fault break vanilla login.
            LOG.error("UniLogin login guard mixin failed: {}", t.getClass().getName());
        }
    }
}
