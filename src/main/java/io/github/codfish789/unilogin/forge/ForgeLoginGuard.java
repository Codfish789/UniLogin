package io.github.codfish789.unilogin.forge;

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

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.IPacket;
import net.minecraft.network.login.ServerLoginNetHandler;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.server.SPlayerListItemPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.server.ServerLifecycleHooks;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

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
    public static boolean isLocked(ServerPlayerEntity player) {
        if (player == null) {
            return false;
        }
        AuthManager rm = UniLoginMod.runtime();
        return rm != null && rm.isLocked(player.getUUID());
    }

    /** UX_STANDARD §5.2: true while this player is locked and frozen inside unilogin:void. */
    public static boolean isVoidFrozen(ServerPlayerEntity player) {
        if (player == null) {
            return false;
        }
        AuthManager rm = UniLoginMod.runtime();
        return rm != null && rm.isVoidFrozen(player.getUUID());
    }

    /** P1-2: called from the packet-listener constructor mixin before any world data is sent. */
    public static void beginPreVoidWindow(ServerPlayerEntity player) {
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
     * task-76 outbound filter, called from the 1.16.5 {@code ServerPlayNetHandler.send} HEAD mixins
     * on the server thread. Drops world-data packets during the pre-void join window, strips
     * player-info (Tab) packets down to the locked player's own entry and drops new metadata /
     * other-player chat / join-leave / Tab header-footer / death-screen packets while locked.
     *
     * @return true when the packet must be cancelled
     */
    public static boolean shouldDropOutbound(ServerPlayerEntity player, IPacket<?> packet) {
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
            boolean voidFilter = rm.voidFilterActive();
            boolean preVoid = rm.shouldFilterPreVoidOutbound(id);
            boolean locked = rm.isLocked(id);
            if (preVoid && LockedPacketFilter.shouldDropPreVoid(packet)) {
                return true;
            }
            if (!voidFilter) {
                // Explicit legacy lockdown / fallback: the in-place protection only. Tab / chat /
                // metadata are NOT hidden here (old mode keeps the world/Tab visible).
                return false;
            }
            if ((preVoid || locked) && LockedPacketFilter.shouldDropLockedWorldState(packet)) {
                // Vanilla sends spawn-position / world-border after PlayerLoggedInEvent, i.e. after
                // the void teleport already consumed the pre-void mark: never leak overworld
                // world-state into the locked void waiting room.
                return true;
            }
            if ((preVoid || locked) && LockedPacketFilter.isPlayerInfo(packet)) {
                // 1.16.5's dedicated-server runtime jar omits the client-only
                // SPlayerListItemPacket getters (getEntries/getAction), so never introspect the
                // packet: drop it and re-send ONLY the locked player's own entry, built
                // server-side from the ServerPlayerEntity. The deliberate send passes via
                // META_BYPASS (which also breaks the recursion).
                if (player.connection != null) {
                    boolean alreadyBypass = isMetaBypass(id);
                    beginMetaBypass(id);
                    try {
                        player.connection.send(new SPlayerListItemPacket(
                                SPlayerListItemPacket.Action.ADD_PLAYER, player));
                    } finally {
                        if (!alreadyBypass) {
                            endMetaBypass(id);
                        }
                    }
                }
                return true;
            }
            // task-96 + task-104: for the whole locked void episode (pre-void join window and in
            // void), drop new Team / Scoreboard / BossBar metadata, Tab header/footer, the
            // combat-kill death screen packet, and selectively other players' chat / join-leave /
            // death system messages.
            if ((preVoid || locked) && (LockedPacketFilter.shouldDropLockedInfo(packet)
                    || LockedPacketFilter.shouldDropLockedChat(packet))) {
                return true;
            }
            return false;
        } catch (Throwable t) {
            LOG.warn("UniLogin outbound guard failed (packet kept): {} packet={}",
                    t.getClass().getSimpleName(), packet.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Called from the movement-packet Mixin at the head of 1.16.5 {@code handleMovePlayer}. For a
     * frozen void session every packet that carries a position is rejected and the client is
     * immediately teleported back to the saved void anchor (keeping the look direction carried by
     * the packet); pure rotation (look-only) packets are allowed through untouched. Returns true
     * when the packet was handled (the caller must cancel the vanilla handler).
     */
    public static boolean freezeVoidMovement(ServerPlayerEntity player, CPlayerPacket packet) {
        if (player == null || packet == null) {
            return false;
        }
        AuthManager rm = UniLoginMod.runtime();
        if (rm == null || !rm.isVoidFrozen(player.getUUID())) {
            return false;
        }
        boolean hasPosition = packet instanceof CPlayerPacket.PositionPacket
                || packet instanceof CPlayerPacket.PositionRotationPacket;
        if (!hasPosition) {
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
                final float yaw = packet.getYRot(player.yRot);
                final float pitch = packet.getXRot(player.xRot);
                final double ax = a[0], ay = a[1], az = a[2];
                // This hook runs at HEAD of handleMovePlayer, i.e. on the netty thread BEFORE
                // PacketThreadUtil.ensureRunningOnSameThread. Never mutate the player from the
                // netty thread: schedule the authoritative correction on the server thread (the
                // tick guard also snaps back every tick as a second line of defence).
                MinecraftServer server = player.getServer();
                if (server != null && !server.isSameThread()) {
                    server.execute(() -> {
                        try {
                            if (player.connection != null && rm.isVoidFrozen(player.getUUID())) {
                                player.connection.teleport(ax, ay, az, yaw, pitch);
                            }
                        } catch (Throwable ignored) {
                            // connection closing
                        }
                    });
                } else {
                    player.connection.teleport(ax, ay, az, yaw, pitch);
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
     * Anti-impersonation gate, called from {@code ServerLoginNetHandler.handleHello} HEAD (1.16.5)
     * — i.e. before login success is sent and before {@code PlayerList.getPlayerForLogin} runs its
     * own duplicate check (which kicks every player with the same UUID). Refusing here guarantees
     * the existing session/connection is never disturbed (RUNTIME §4.1 #4).
     *
     * @return true when this login was refused and the caller must cancel the method
     */
    public static boolean rejectDuplicateLogin(ServerLoginNetHandler listener, GameProfile profile) {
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
            UUID id = PlayerEntity.createPlayerUUID(profile);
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
}
