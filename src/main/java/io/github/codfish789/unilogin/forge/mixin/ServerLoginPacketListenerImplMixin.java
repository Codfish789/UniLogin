package io.github.codfish789.unilogin.forge.mixin;

import com.mojang.authlib.GameProfile;

import io.github.codfish789.unilogin.forge.ForgeLoginGuard;

import net.minecraft.server.network.ServerLoginPacketListenerImpl;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anti-impersonation at the earliest stable login hook: {@code handleAcceptedLogin} HEAD, before
 * login success is sent and before Forge's {@code PlayerList.getPlayerForLogin} kicks players that
 * share the incoming UUID. In Forge 47.4.32 the vanilla-style duplicate kick lives in
 * {@code getPlayerForLogin} (called from this method), so intercepting {@code placeNewPlayer} alone
 * would be too late — the existing player would already be disconnected.
 *
 * <p>On refusal the Mixin cancels the method after the login listener has sent a localized
 * vanilla disconnect to the NEW connection only; the old session, its connection and player list
 * entry are never touched.</p>
 */
@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class ServerLoginPacketListenerImplMixin {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    // 1.17.1 keeps gameProfile package-private; @Shadow resolves it inside the mixin.
    @Shadow
    private GameProfile gameProfile;

    @Inject(method = "handleAcceptedLogin", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateLogin(CallbackInfo ci) {
        try {
            ServerLoginPacketListenerImpl self = (ServerLoginPacketListenerImpl) (Object) this;
            GameProfile profile = this.gameProfile;
            if (ForgeLoginGuard.rejectDuplicateLogin(self, profile)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // ForgeLoginGuard already logs; never let a guard fault break vanilla login.
            LOG.error("UniLogin login guard mixin failed: {}", t.getClass().getName());
        }
    }
}
