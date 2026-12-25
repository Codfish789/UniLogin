package io.github.codfish789.unilogin.neoforge.mixin;

import io.github.codfish789.unilogin.neoforge.UniLoginServer;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.4.1 duplicate-login guard (task-81 P1 equivalent), login stage.
 *
 * <p>26.4.1 vanilla {@code ServerLoginPacketListenerImpl.handleHello} starts verification, and the
 * duplicate-login disconnect of the EXISTING session can happen before the configuration handler
 * or {@code PlayerList.placeNewPlayer} runs. Intercept the login hello at HEAD, before verification
 * starts: if an online player has the same (case-insensitive) name or the same UUID, disconnect
 * only the NEW connection with the localized already-online text and cancel the hello. The
 * existing session (void-locked or authenticated) is never touched.
 * {@code ServerConfigurationPacketListenerMixin.handleConfigurationFinished} remains a second
 * layer (e.g. UUID match with a different name in online mode), and dormant online-mode /
 * LAN-without-auth setups are unaffected.</p>
 */
@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class ServerLoginPacketListenerMixin {
    @Inject(method = "handleHello", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateAtHello(ServerboundHelloPacket packet, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && packet != null
                    && s.rejectDuplicateLoginIdentity(packet.name(), packet.profileId())) {
                try {
                    ((ServerLoginPacketListenerImpl) (Object) this).disconnect(s.duplicateLoginMessage());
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
