package io.github.codfish789.unilogin.fabric.mixin;

import com.mojang.authlib.GameProfile;
import io.github.codfish789.unilogin.fabric.UniLoginServer;
import net.minecraft.network.ClientConnection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginNetworkHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * task-89 P1 (1.20.4 port of 1.20.1-Fabric task-81): reject duplicate logins BEFORE vanilla
 * kicks the old session.
 *
 * <p>In Minecraft 1.20.4 the duplicate-login handling lives in
 * {@code ServerLoginNetworkHandler.tickVerify(GameProfile)}: after authentication it calls
 * {@code PlayerManager.disconnectDuplicateLogins(profile)} which disconnects the <b>existing</b>
 * online player with {@code multiplayer.disconnect.duplicate_login} and makes the new connection
 * wait for that disconnect. Our earlier {@code PlayerManager.onPlayerConnect} /
 * {@code ServerConfigurationNetworkHandler.onReady} hooks are too late: the old session is
 * already gone by then.</p>
 *
 * <p>This mixin injects at the HEAD of {@code tickVerify}: if the profile matches (same UUID or
 * same case-insensitive username) an online player, {@code UniLoginServer.rejectDuplicateLogin}
 * disconnects ONLY the new login connection with the localized already-online message and logs
 * the audit event; the existing session (void-locked or authenticated) is never touched. When
 * the old session is gone, normal reconnect proceeds through vanilla unchanged; dormant
 * online-mode / LAN-without-auth setups are unaffected (see rejectDuplicateLogin).</p>
 */
@Mixin(ServerLoginNetworkHandler.class)
public abstract class ServerLoginNetworkHandlerMixin {
    @Shadow
    @Final
    MinecraftServer server;

    @Shadow
    @Final
    ClientConnection connection;

    /** Connections already rejected by this guard (mixin-class static, not merged into target). */
    private static final Set<ClientConnection> UNILOGIN_REJECTED =
            Collections.newSetFromMap(new WeakHashMap<>());

    @Inject(method = "tickVerify", at = @At("HEAD"), cancellable = true)
    private void unilogin$rejectDuplicateBeforeVanilla(GameProfile profile, CallbackInfo ci) {
        try {
            ClientConnection conn = this.connection;
            if (conn == null) {
                return;
            }
            if (UNILOGIN_REJECTED.contains(conn)) {
                ci.cancel();
                return;
            }
            UniLoginServer s = UniLoginServer.peek();
            if (s != null && s.rejectDuplicateLogin(conn, profile, this.server)) {
                UNILOGIN_REJECTED.add(conn);
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // never let the anti-duplicate guard break normal login
        }
    }
}
