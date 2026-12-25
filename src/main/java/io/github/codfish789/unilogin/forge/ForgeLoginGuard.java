package io.github.codfish789.unilogin.forge;

import java.util.UUID;

import com.mojang.authlib.GameProfile;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraftforge.server.ServerLifecycleHooks;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bridge between the server-side Mixins and the loader-independent UniLogin runtime. Kept free of
 * client classes so the Universal Jar can be loaded on a dedicated server (RUNTIME §6).
 */
public final class ForgeLoginGuard {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    private ForgeLoginGuard() {
    }

    /** True while this online player's UniLogin session exists and is locked (not authenticated/exempt). */
    public static boolean isLocked(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        AuthManager rm = UniLoginMod.runtime();
        return rm != null && rm.isLocked(player.getUUID());
    }

    /**
     * Auth dormancy (RUNTIME §4.1: online-mode sleep / singleplayer / LAN auth disabled) disables
     * every UniLogin protection including duplicate-login refusal, so vanilla behaviour is kept.
     */
    private static boolean isAuthDormant(MinecraftServer server, Config cfg) {
        if (server.usesAuthentication() && !cfg.auth.enableInOnlineMode) {
            return true;
        }
        if (!server.isDedicatedServer() && !server.isPublished()) {
            return true; // plain singleplayer world
        }
        return !server.isDedicatedServer() && !cfg.lan.authEnabled;
    }

    /**
     * Anti-impersonation gate (RUNTIME §4.1 #4 / UX hardening): called from
     * {@code ServerLoginPacketListenerImpl.verifyLoginAndFinishConnectionSetup(GameProfile)} HEAD —
     * i.e. after the handshake but before login success, before any Play-phase packet, and before
     * vanilla {@code PlayerList.disconnectAllPlayersWithProfile} kicks every existing player that
     * shares the incoming UUID.
     *
     * <p>If any player with the same UUID or the same username (case-insensitive) is already online
     * — in any authentication state — the NEW login is refused through the vanilla login-phase
     * disconnect with the localized {@code unilogin.kick.alreadyOnline} text. The existing session,
     * its connection and player-list entry are never touched; no S2C_KICK frame is sent (PROTOCOL
     * §7) and no account row is written.</p>
     *
     * @return true when this login was refused and the caller must cancel the method
     */
    public static boolean rejectDuplicateLogin(ServerLoginPacketListenerImpl listener, GameProfile profile) {
        if (listener == null || profile == null || profile.getName() == null || profile.getName().isEmpty()) {
            return false;
        }
        AuthManager rm = UniLoginMod.runtime();
        if (rm == null) {
            return false;
        }
        try {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            Config cfg = rm.config();
            if (server == null || cfg == null) {
                return false;
            }
            if (isAuthDormant(server, cfg)) {
                return false;
            }
            final UUID incoming = profile.getId();
            final String incomingName = profile.getName();
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                if (online == null) {
                    continue;
                }
                boolean sameUuid = incoming != null && incoming.equals(online.getUUID());
                boolean sameName = incomingName.equalsIgnoreCase(online.getScoreboardName());
                if (!sameUuid && !sameName) {
                    continue;
                }
                // Never kick the existing session: refuse the new connection before it enters Play.
                String message = rm.i18n().text(cfg.language.defaultLocale, "unilogin.kick.alreadyOnline");
                LOG.info("UniLogin refused duplicate login for {} (existing online session '{}', sameUuid={})",
                        incomingName, online.getScoreboardName(), sameUuid);
                listener.disconnect(Components.fromLegacy(message));
                return true;
            }
            return false;
        } catch (Throwable t) {
            // Never crash the login pipeline; the PlayerLoggedInEvent session layer still refuses
            // same-UUID duplicates (after vanilla's check) as a second line of defence.
            LOG.error("UniLogin duplicate-login guard failed: {}", t.getClass().getName());
            return false;
        }
    }
}
