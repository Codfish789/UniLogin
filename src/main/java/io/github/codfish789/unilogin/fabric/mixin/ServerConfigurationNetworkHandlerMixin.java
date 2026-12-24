package io.github.codfish789.unilogin.fabric.mixin;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.packet.c2s.config.ReadyC2SPacket;
import net.minecraft.server.MinecraftServer;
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
    protected MinecraftServer server;

    @Shadow
    protected ClientConnection connection;

    @Shadow
    @Final
    private GameProfile profile;

    @Inject(method = "onReady", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateBeforeAccept(ReadyC2SPacket packet, CallbackInfo ci) {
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
