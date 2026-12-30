package io.github.codfish789.unilogin.neoforge.mixin;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.neoforge.ConfigurationTransition;
import io.github.codfish789.unilogin.neoforge.UniLoginServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.configuration.ServerboundFinishConfigurationPacket;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.4.1 adaptation of the task-81 P1 duplicate-login guard, configuration stage.
 *
 * <p>26.4.1 {@code ServerConfigurationPacketListenerImpl.handleConfigurationFinished} performs
 * the vanilla {@code PlayerList.getPlayer(uuid) != null -> disconnect(DUPLICATE_LOGIN)} check and
 * then calls {@code placeNewPlayer} + {@code PlayerListMixin.placeNewPlayer}. Intercept it after the thread check
 * to reject only the NEW connection with the localized already-online message before vanilla can
 * disconnect the existing session (void-locked or authenticated), matching UUID or
 * case-insensitive name. The login-hello guard remains the first layer; normal reconnects, dormant
 * online-mode and LAN-without-auth setups are unaffected.</p>
 */
@Mixin(ServerConfigurationPacketListenerImpl.class)
public abstract class ServerConfigurationPacketListenerMixin {
    @Shadow
    protected abstract GameProfile playerProfile();

    @Inject(method = "handleConfigurationFinished",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/network/PacketProcessor;)V",
                    shift = At.Shift.AFTER),
            cancellable = true)
    private void unilogin$rejectDuplicateBeforeAccept(ServerboundFinishConfigurationPacket packet, CallbackInfo ci) {
        try {
            UniLoginServer s = UniLoginServer.peek();
            if (s == null) {
                return;
            }
            GameProfile profile = this.playerProfile();
            if (profile != null && s.rejectDuplicateLogin(null, profile, s.getServer())) {
                try {
                    ((ServerConfigurationPacketListenerImpl) (Object) this).disconnect(s.duplicateLoginMessage());
                } catch (Throwable ignored) {
                    // audit/old session already handled; never break normal login handling
                }
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let the anti-duplicate guard break normal login
        }
    }

    // NeoForge 26.4.1 updates the filters on the channel event loop during outbound setup.
    // An unmodified peer triggers a second update on the server thread immediately afterwards.
    // Wait for the first update before the two can remove or add the same pipeline handler.
    @Inject(method = "handleConfigurationFinished",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/Connection;setupOutboundProtocol(Lnet/minecraft/network/ProtocolInfo;)V",
                    shift = At.Shift.AFTER),
            cancellable = true)
    private void unilogin$finishOutboundSetup(ServerboundFinishConfigurationPacket packet, CallbackInfo ci) {
        ServerConfigurationPacketListenerImpl listener = (ServerConfigurationPacketListenerImpl) (Object) this;
        if (listener.getConnectionType() != ConnectionType.OTHER) {
            return;
        }
        var channel = listener.getConnection().channel();
        if (channel == null || !channel.isActive()) {
            ci.cancel();
            return;
        }
        var loop = channel.eventLoop();
        if (!loop.inEventLoop() && !ConfigurationTransition.awaitOutboundSetup(loop)) {
            ci.cancel();
            listener.disconnect(Component.translatable("disconnect.timeout"));
        }
    }
}
