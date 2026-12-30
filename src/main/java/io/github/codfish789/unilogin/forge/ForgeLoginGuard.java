package io.github.codfish789.unilogin.forge;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.authlib.GameProfile;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoPacket;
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
    /**
     * task-96: players for which the outbound filter is deliberately bypassed while UniLogin sends
     * its own active clear/hide/resync metadata packets (team/scoreboard/bossbar remove on /logout
     * relock; player-list removal of others; auth resync). Only set around synchronous server-thread
     * sends; immediately cleared in a finally block.
     */
    private static final Set<UUID> META_BYPASS = ConcurrentHashMap.newKeySet();

    private ForgeLoginGuard() {
    }

    public static void beginMetaBypass(UUID playerId) {
        if (playerId != null) {
            META_BYPASS.add(playerId);
        }
    }

    public static void endMetaBypass(UUID playerId) {
        if (playerId != null) {
            META_BYPASS.remove(playerId);
        }
    }

    public static boolean isMetaBypass(UUID playerId) {
        return playerId != null && META_BYPASS.contains(playerId);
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

    /** P1-2: called from the packet-listener constructor mixin before any world data is sent. */
    public static void beginPreVoidWindow(ServerPlayer player) {
        if (player == null) {
            return;
        }
        AuthManager rm = UniLoginMod.runtime();
        if (rm == null || !rm.voidFilterActive() || ForgeEvents.isFakePlayer(player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server != null && !ForgeEvents.isExemptJoin(server, player.getScoreboardName(), rm.config())) {
            rm.markPreVoidPending(player.getUUID());
        }
    }

    /**
     * task-76 outbound filter, called from the ServerGamePacketListenerImpl.send HEAD mixin on the
     * server thread. Drops world-data packets during the pre-void join window and strips player-info
     * (Tab) packets down to the locked player's own entry; after authentication the full Tab list is
     * restored via {@code RuntimeBridge.restorePlayerList}.
     *
     * @return true when the packet must be cancelled
     */
    public static boolean shouldDropOutbound(ServerPlayer player, Packet<?> packet) {
        if (player == null || packet == null) {
            return false;
        }
        AuthManager rm = UniLoginMod.runtime();
        if (rm == null) {
            return false;
        }
        try {
            UUID id = player.getUUID();
            // task-96: deliberate clear/hide/resync packets sent by UniLogin itself must pass.
            if (isMetaBypass(id)) {
                return false;
            }
            boolean preVoid = rm.shouldFilterPreVoidOutbound(id);
            boolean locked = rm.isLocked(id);
            if (preVoid && LockedPacketFilter.shouldDropPreVoid(packet)) {
                return true;
            }
            if ((preVoid || locked) && LockedPacketFilter.isPlayerInfo(packet)) {
                ClientboundPlayerInfoPacket info = (ClientboundPlayerInfoPacket) packet;
                List<ClientboundPlayerInfoPacket.PlayerUpdate> entries = info.getEntries();
                boolean onlySelf = entries.size() == 1 && entries.get(0).getProfile() != null
                        && id.equals(entries.get(0).getProfile().getId());
                if (onlySelf) {
                    return false;
                }
                if (info.getAction() == ClientboundPlayerInfoPacket.Action.ADD_PLAYER) {
                    boolean includesSelf = false;
                    for (ClientboundPlayerInfoPacket.PlayerUpdate e : entries) {
                        if (e.getProfile() != null && id.equals(e.getProfile().getId())) {
                            includesSelf = true;
                        }
                    }
                    if (includesSelf && player.connection != null) {
                        // Drop the mixed batch, then deliver only our own entry (recurses once and
                        // passes the onlySelf check above).
                        player.connection.send(new ClientboundPlayerInfoPacket(
                                ClientboundPlayerInfoPacket.Action.ADD_PLAYER, player));
                    }
                }
                return true;
            }
            // task-96 + task-104: for the whole locked void episode (pre-void join window and in
            // void), drop new Team / Scoreboard / BossBar metadata, Tab header/footer, the
            // combat-kill death screen packet, and selectively other players' chat / join-leave /
            // death system messages. UniLogin's own literal SYSTEM chat, command feedback,
            // title/subtitle/actionbar and GAME_INFO stay untouched (see shouldDropLockedChat).
            if (rm.voidFilterActive() && (preVoid || locked)) {
                if (LockedPacketFilter.shouldDropLockedInfo(packet)
                        || LockedPacketFilter.shouldDropLockedChat(packet)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            LOG.warn("UniLogin outbound guard failed (packet kept): {}", t.getClass().getSimpleName());
            return false;
        }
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
                // task-197 (MoveGuard B): act only when the packet position really moved beyond
                // the void anchor epsilon. A stationary client still sends PosRot every ~20 ticks
                // (positionReminder); teleporting for those unchanged packets caused a
                // teleport <-> PosRot rubber-band loop. Unchanged / look-only PosRot passes to
                // vanilla so the packet's rotation is applied and no redundant teleport is sent.
                double px = packet.getX(player.getX());
                double py = packet.getY(player.getY());
                double pz = packet.getZ(player.getZ());
                boolean moved = IsolationPolicy.movedBeyond(px, py, pz, a[0], a[1], a[2],
                        IsolationPolicy.VOID_MOVE_EPSILON);
                if (!MoveGuardPolicy.shouldCancelAndSnap(true, moved)) {
                    return false;
                }
                double movedDistance = Math.sqrt(
                        (px - a[0]) * (px - a[0]) + (py - a[1]) * (py - a[1]) + (pz - a[2]) * (pz - a[2]));
                // follow-up G: a cross-dimension relock can make the client briefly send a
                // respawn/stale PosRot at the void dimension spawn ((8.5,65,8.5), default yaw
                // -180) before the anchor teleport is applied. Adopting that rotation flipped the
                // void look 0 -> -180 (r1/r2 lookStableDiff=180, racing the baseline). Only trust
                // the packet rotation for a plausible near-anchor movement; a far stale teleport
                // artifact is snapped with the server's current (anchor) look, ignoring its yaw.
                boolean adoptPacketLook = MoveGuardPolicy.shouldAdoptPacketLook(movedDistance);
                float yaw = adoptPacketLook ? packet.getYRot(player.getYRot()) : player.getYRot();
                float pitch = adoptPacketLook ? packet.getXRot(player.getXRot()) : player.getXRot();
                // This hook runs at HEAD of handleMovePlayer, i.e. on the netty thread BEFORE
                // PacketUtils.ensureRunningOnSameThread. Never mutate the player from the netty
                // thread: schedule the authoritative correction on the server thread (the tick
                // guard also snaps back every tick as a second line of defence).
                MinecraftServer server = player.getServer();
                if (server != null && !server.isSameThread()) {
                    server.execute(() -> {
                        try {
                            if (player.connection != null && rm.isVoidFrozen(player.getUUID())) {
                                player.connection.teleport(a[0], a[1], a[2], yaw, pitch);
                            }
                        } catch (Throwable ignored) {
                            // connection closing
                        }
                    });
                } else {
                    player.connection.teleport(a[0], a[1], a[2], yaw, pitch);
                }
                return true;
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin void freeze correction failed: {}", t.getClass().getSimpleName());
        }
        // locked position packet with no anchor/connection yet: freeze it (fail-closed as before)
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
