package io.github.codfish789.unilogin.core;

import java.util.Collections;

import com.mojang.authlib.GameProfile;

import net.minecraft.server.network.ServerLoginPacketListenerImpl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bridge between the server-side Mixin guards and the loader-independent UniLogin runtime for
 * NeoForge 47.x. Deliberately free of client-only references so the Universal Jar can load on a
 * dedicated server (RUNTIME §6).
 */
public final class LoginGuard {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    private LoginGuard() {
    }

    /**
     * Anti-impersonation gate, called from {@code ServerLoginPacketListenerImpl.handleAcceptedLogin}
     * HEAD — before login success is sent and before NeoForge's {@code PlayerList.getPlayerForLogin}
     * kicks every online player sharing the incoming UUID. Refusing here is what guarantees the
     * existing session/connection is never disturbed (RUNTIME §4.1 #4).
     *
     * <p>On refusal the NEW login receives the vanilla login-state disconnect packet with the
     * localized {@code unilogin.kick.alreadyOnline} text (never an S2C_KICK frame; PROTOCOL §7),
     * and the caller cancels {@code handleAcceptedLogin} so no player is created or added. The old
     * session, its connection and its player-list entry are untouched.</p>
     *
     * @return true when this login was refused and the caller must cancel the method
     */
    public static boolean rejectDuplicateLogin(ServerLoginPacketListenerImpl listener, GameProfile profile) {
        if (listener == null || profile == null) {
            return false;
        }
        AuthManager auth = UniLoginRuntime.auth();
        if (auth == null) {
            return false;
        }
        try {
            if (!auth.preJoinReject(profile)) {
                return false;
            }
            try {
                listener.disconnect(McText.kick(auth.i18n(), auth.config().defaultLocale,
                        "unilogin.kick.alreadyOnline", Collections.emptyMap()));
            } catch (Throwable t) {
                // Still cancel so vanilla never reaches getPlayerForLogin and kicks the old player.
                LOG.warn("UniLogin: failed to send duplicate-login disconnect ({})", t.getClass().getSimpleName());
            }
            return true;
        } catch (Throwable t) {
            // Never crash the login pipeline; the PlayerLoggedInEvent checks remain as fallback.
            LOG.error("UniLogin: duplicate-login guard failed ({})", t.getClass().getSimpleName());
            return false;
        }
    }
}
