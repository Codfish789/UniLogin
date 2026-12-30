package io.github.codfish789.unilogin.mixin;

import java.net.SocketAddress;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.runtime.LoginExemptionPolicy;
import io.github.codfish789.unilogin.fabric.Components;
import io.github.codfish789.unilogin.fabric.TrueUuidBridge;
import io.github.codfish789.unilogin.fabric.UniLoginChannelGuard;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.ClientConnection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerManager;
import net.minecraft.text.Text;
import net.minecraft.world.dimension.DimensionType;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Player join gate (vanilla {@code PlayerManager.method_12827(ClientConnection, ServerPlayerEntity)}
 * = initializeConnectionToPlayer):
 * <ul>
 *   <li>{@code method_21386(SocketAddress, GameProfile)} (canPlayerLogin, login phase, returns a
 *       rejection Text or null): UniLogin duplicate-login gate via
 *       {@link AuthManager#preJoinReject} — runs BEFORE vanilla's getPlayerByUUID duplicate kick,
 *       preserving the old session (both authenticated and still-locked) and refusing
 *       same-name/case-variant new connections with a real login-phase disconnect reason.</li>
 *   <li>TAIL: install the per-connection Netty guards (fail-closed), compute exemptions, notify
 *       the runtime ({@code onPlayerJoin}) and clear the metadata that vanilla already wrote for
 *       the locked player (others in Tab, teams/scoreboard, Tab header, chat not yet).</li>
 * </ul>
 */
@Mixin(PlayerManager.class)
public abstract class PlayerManagerMixin {
    private static final Logger unilogin$LOG = LogManager.getLogger("UniLogin");

    @Inject(method = "method_21386", at = @At("RETURN"), cancellable = true)
    private void unilogin$dupGate(SocketAddress address, GameProfile profile, CallbackInfoReturnable<Text> cir) {
        if (cir.getReturnValue() != null) {
            return; // vanilla already rejects (e.g. banned)
        }
        AuthManager rm = UniLoginFabric.runtime();
        if (rm == null || profile == null) {
            return;
        }
        final PlayerManager self = (PlayerManager) (Object) this;
        final MinecraftServer server = self.getServer();
        final String name = profile.getName();
        final UUID uuid = profile.getId();
        boolean exempt = UniLoginFabric.isExemptJoin(server, name, rm.config(), true);
        if (exempt) {
            return;
        }
        String reject = null;
        try {
            reject = rm.preJoinReject(uuid, name, uuid);
        } catch (Throwable t) {
            unilogin$LOG.error("UniLogin duplicate-login guard failed: {}", t.getClass().getSimpleName());
        }
        if (reject != null) {
            unilogin$LOG.info("UniLogin duplicate-login gate rejected {} (old session preserved)", name);
            cir.setReturnValue(Components.fromLegacy(reject));
        }
    }

    @Inject(method = "method_12827", at = @At("TAIL"))
    private void unilogin$onJoined(ClientConnection connection, ServerPlayerEntity player, CallbackInfo ci) {
        AuthManager rm = UniLoginFabric.runtime();
        if (rm == null || player == null) {
            return;
        }
        final PlayerManager self = (PlayerManager) (Object) this;
        final MinecraftServer server = self.getServer();
        final Config cfg = rm.config();
        final UUID uuid = player.getUuid();
        final String name = player.getGameProfile().getName();
        boolean exempt = UniLoginFabric.isExemptJoin(server, name, cfg, false);
        if (!exempt) {
            if (!UniLoginChannelGuard.install(player)) {
                unilogin$LOG.error("UniLogin guard install failed for {}; disconnecting (fail-closed)", name);
                try {
                    connection.disconnect(Components.fromLegacy(
                            "\u00a7cUniLogin: security guard could not be installed. Please reconnect."));
                } catch (Throwable ignored) {
                    // connection closing
                }
                return;
            }
        }
        boolean strong = false;
        if (!exempt) {
            if (LoginExemptionPolicy.verifiedByOnlineMode(server.isDedicated(), server.isOnlineMode(), cfg.auth.enableInOnlineMode)) {
                strong = true; // online-mode session already verified by Mojang
            }
            if (!strong) {
                strong = TrueUuidBridge.isStrongPremium(player.getUuid());
            }
        }
        try {
            rm.onPlayerJoin(uuid, name, uuid, exempt, strong);
            if (!exempt) {
                rm.bridge().onRelockInfoHide(uuid);
            }
        } catch (Throwable t) {
            unilogin$LOG.error("UniLogin onPlayerJoin failed for {}: {}", name, t.getClass().getSimpleName());
        }
    }

    /**
     * Respawn hook: vanilla {@code PlayerManager.method_1985(oldPlayer, dimension, alive)} returns
     * the respawned ServerPlayerEntity. Notify AuthManager so a still-locked session adopts the
     * respawn position as its new anchor (the tick immediately keeps pulling the player to it and
     * the reminder HUD continues); authenticated sessions are ignored by AuthManager.onRespawn.
     */
    @Inject(method = "method_1985", at = @At("RETURN"))
    private void unilogin$onRespawn(ServerPlayerEntity oldPlayer, DimensionType dimension, boolean alive,
                                    CallbackInfoReturnable<ServerPlayerEntity> cir) {
        AuthManager rm = UniLoginFabric.runtime();
        if (rm == null || oldPlayer == null) {
            return;
        }
        try {
            double[] before = rm.bridge().position(oldPlayer.getUuid());
            rm.onRespawn(oldPlayer.getUuid());
            double[] after = rm.bridge().position(oldPlayer.getUuid());
            unilogin$LOG.info("UniLogin respawn hook: {} respawned at ({}, {}, {}) -> anchorY {} (safeAnchorY used)",
                    oldPlayer.getGameProfile().getName(),
                    after == null ? "?" : String.format(java.util.Locale.ROOT, "%.1f", after[0]),
                    after == null ? "?" : String.format(java.util.Locale.ROOT, "%.1f", after[1]),
                    after == null ? "?" : String.format(java.util.Locale.ROOT, "%.1f", after[2]),
                    before == null ? "?" : String.format(java.util.Locale.ROOT, "%.1f", before[1]));
        } catch (Throwable t) {
            unilogin$LOG.warn("UniLogin respawn hook failed: {}", t.getClass().getSimpleName());
        }
    }
}
