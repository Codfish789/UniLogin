package io.github.codfish789.unilogin.forge;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraftforge.fmllegacy.server.ServerLifecycleHooks;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/**
 * Bridge between the server-side Mixins and the loader-independent UniLogin runtime. Kept free
 * of any client classes so the Universal Jar can be loaded on a dedicated server (RUNTIME §6).
 */
public final class ForgeLoginGuard {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    private ForgeLoginGuard() {
    }

    /** True while this player's UniLogin session exists and is locked (not authenticated/exempt). */
    public static boolean isLocked(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        AuthManager rm = UniLoginMod.runtime();
        return rm != null && rm.isLocked(player.getUUID());
    }

    /** UX_STANDARD §5.2: true while this player is locked and frozen inside unilogin:void. */
    public static boolean isVoidFrozen(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        AuthManager rm = UniLoginMod.runtime();
        return rm != null && rm.isVoidFrozen(player.getUUID());
    }

    /**
     * Called from the movement-packet Mixin at the head of {@code handleMovePlayer}. For a frozen
     * void session every packet that carries a position is rejected and the client is immediately
     * teleported back to the saved void anchor (keeping the look direction carried by the packet);
     * pure rotation (look-only) packets are allowed through untouched. Returns true when the packet
     * was handled (the caller must cancel the vanilla handler).
     */
    public static boolean freezeVoidMovement(ServerPlayer player, ServerboundMovePlayerPacket packet) {
        if (player == null || packet == null) {
            return false;
        }
        AuthManager rm = UniLoginMod.runtime();
        if (rm == null || !rm.isVoidFrozen(player.getUUID())) {
            return false;
        }
        if (!packet.hasPosition()) {
            return false; // look-only: allow mouse-look; vanilla updates yaw/pitch
        }
        try {
            double[] a = rm.anchor(player.getUUID());
            if (a != null && a.length >= 5 && player.connection != null) {
                float yaw = packet.getYRot(player.getYRot());
                float pitch = packet.getXRot(player.getXRot());
                // Immediate authoritative correction; the client confirms via teleport_confirm.
                player.connection.teleport(a[0], a[1], a[2], yaw, pitch);
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin void freeze correction failed: {}", t.getClass().getSimpleName());
        }
        return true;
    }

    /**
     * Anti-impersonation gate, called from {@code ServerLoginPacketListenerImpl.handleAcceptedLogin}
     * HEAD — i.e. after the handshake but before login success is sent and before Forge's
     * {@code PlayerList.getPlayerForLogin} runs its own duplicate check (which kicks every player
     * with the same UUID). Refusing here is what guarantees the existing session/connection is
     * never disturbed (RUNTIME §4.1 #4).
     *
     * <p>On refusal the new login is disconnected through the vanilla login-state disconnect
     * packet with the localized {@code unilogin.kick.alreadyOnline} text (never an S2C_KICK frame;
     * PROTOCOL §7), one ALREADY_ONLINE audit record is written by {@link AuthManager#preJoinReject},
     * and the caller cancels {@code handleAcceptedLogin} so no player is created or added.</p>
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
            if (ForgeEvents.isExemptJoin(server, profile.getName(), cfg)) {
                // Auth is dormant/exempt as a whole: keep vanilla behaviour (RUNTIME §3.6).
                return false;
            }
            // Same UUID vanilla will use (online-mode: profile UUID; offline: OfflinePlayer name UUID).
            // 1.17.1 has no UUIDUtil helper; compute the vanilla offline formula here.
            UUID id = uuidFor(profile);
            String message = rm.preJoinReject(id, profile.getName(), id);
            if (message == null) {
                return false;
            }
            LOG.info("UniLogin refused duplicate connection before login success: {}", profile.getName());
            listener.disconnect(Components.fromLegacy(message));
            return true;
        } catch (Throwable t) {
            // Never crash the login pipeline; the PlayerLoggedInEvent layer still refuses variants.
            LOG.error("UniLogin duplicate-login guard failed: {}", t.getClass().getName());
            return false;
        }
    }

    private static UUID uuidFor(GameProfile profile) {
        UUID existing = profile.getId();
        if (existing != null) {
            return existing;
        }
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + profile.getName()).getBytes(StandardCharsets.UTF_8));
    }
}
