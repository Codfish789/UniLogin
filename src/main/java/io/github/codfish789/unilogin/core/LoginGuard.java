package io.github.codfish789.unilogin.core;

import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * Server-side guards called from the common (server) Mixins: the pre-Play anti-impersonation gate
 * and the locked-state Tab-completion gate (RUNTIME.md §4.1 / UX_STANDARD.md §4). Kept free of
 * client classes so the Universal Jar loads on a dedicated server.
 */
public final class LoginGuard {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    private LoginGuard() {
    }

    /** True while this online player's UniLogin session exists and is locked (not authenticated/exempt). */
    public static boolean isLocked(ServerPlayer player) {
        if (AuthManager.isFakePlayer(player)) {
            return false;
        }
        AuthManager rm = UniLoginRuntime.auth();
        return rm != null && rm.isLockedPlayer(player);
    }

    /**
     * Auth dormancy (online-mode sleep / plain singleplayer / LAN auth disabled) disables every
     * UniLogin guard including duplicate-login refusal, so vanilla behaviour is preserved.
     * H-03: dedicated server online-mode check must not disable LAN auth on integrated servers.
     */
    static boolean isAuthDormant(MinecraftServer server, Config cfg) {
        if (server == null || cfg == null) {
            return true;
        }
        if (server.isDedicatedServer()) {
            return server.usesAuthentication() && !cfg.enableInOnlineMode;
        }
        if (!server.isPublished()) {
            return true; // plain singleplayer world
        }
        return !cfg.lanAuthEnabled;
    }

    /**
     * Anti-impersonation gate, called from {@code ServerLoginPacketListenerImpl
     * .verifyLoginAndFinishConnectionSetup(GameProfile)} HEAD on the server main thread — i.e.
     * after the handshake but BEFORE login success, before any Play-phase packet, and before
     * vanilla {@code PlayerList.disconnectAllPlayersWithProfile} would kick every existing player
     * sharing the incoming UUID.
     *
     * <p>If any player with the same UUID or the same username (case-insensitive) is already
     * online (in any authentication state), the NEW login is refused via the vanilla login-phase
     * disconnect with the localized {@code unilogin.kick.alreadyOnline} text. The existing
     * session, its connection and player-list entry are never touched; no S2C_KICK frame is sent
     * and no account row is written. The PlayerLoggedInEvent session check remains as a second
     * line of defence.</p>
     *
     * @return true when this login was refused and the caller must cancel the vanilla method
     */
    public static boolean rejectDuplicateLogin(ServerLoginPacketListenerImpl listener, GameProfile profile) {
        if (listener == null || profile == null || profile.getName() == null || profile.getName().isEmpty()) {
            return false;
        }
        AuthManager rm = UniLoginRuntime.auth();
        if (rm == null) {
            return false;
        }
        try {
            MinecraftServer server = rm.server();
            Config cfg = rm.config();
            if (server == null || cfg == null || isAuthDormant(server, cfg)) {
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
                Component message = McText.kick(rm.i18n(), cfg.defaultLocale, "unilogin.kick.alreadyOnline",
                        java.util.Collections.emptyMap());
                LOG.info("UniLogin refused duplicate login for {} (existing online session '{}', sameUuid={})",
                        incomingName, online.getScoreboardName(), sameUuid);
                listener.disconnect(message);
                return true;
            }
            return false;
        } catch (Throwable t) {
            // Never crash the login pipeline; the PlayerLoggedInEvent session layer still refuses
            // same-UUID duplicates as a second line of defence.
            LOG.error("UniLogin duplicate-login guard failed: {}", t.getClass().getName());
            return false;
        }
    }
}
