package io.github.codfish789.unilogin.forge.mixin;

import com.mojang.authlib.GameProfile;

import io.github.codfish789.unilogin.forge.ForgeLoginGuard;

import net.minecraft.network.login.ServerLoginNetHandler;
import net.minecraft.network.login.client.CLoginStartPacket;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anti-impersonation at the earliest stable login hook: {@code handleHello(CLoginStartPacket)}
 * HEAD, before login success is sent and before {@code PlayerList.getPlayerForLogin} kicks
 * players that share the incoming UUID. Intercepting after that point would be too late: the
 * existing authenticated player would already be disconnected.
 *
 * <p>The incoming profile is taken from the packet argument (no private-field access needed).
 * At this point the UUID is the same value vanilla will use ({@code PlayerEntity.createPlayerUUID}:
 * profile id when present, otherwise the offline name UUID). On refusal the Mixin cancels
 * {@code handleHello} after the login listener has sent a localized vanilla disconnect to the
 * NEW connection only; the old session, its connection and player list entry are never
 * touched.</p>
 */
@Mixin(ServerLoginNetHandler.class)
public abstract class ServerLoginPacketListenerImplMixin {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    @Inject(method = "handleHello", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateLogin(CLoginStartPacket packet, CallbackInfo ci) {
        try {
            ServerLoginNetHandler self = (ServerLoginNetHandler) (Object) this;
            GameProfile profile = packet == null ? null : packet.getGameProfile();
            if (ForgeLoginGuard.rejectDuplicateLogin(self, profile)) {
                ci.cancel();
            }
        } catch (Throwable t) {
            // ForgeLoginGuard already logs; never let a guard fault break vanilla login.
            LOG.error("UniLogin login guard mixin failed: {}", t.getClass().getName());
        }
    }
}
