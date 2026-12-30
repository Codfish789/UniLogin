package io.github.codfish789.unilogin.forge;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 2026-12-25 bridge between the server-side packet Mixins and the OS-independent UniLogin
 * runtime. Handles the pre-void outbound filter gate, locked metadata hiding, hard-freeze
 * movement snap-back (look-only allowed), late ClientSettings locale refresh and ghost-resync for
 * denied interaction packets.
 */
public final class ForgeIsolationGuard {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    private ForgeIsolationGuard() {
    }

    private static AuthManager rm() {
        return UniLoginMod.runtime();
    }

    /**
     * Marks the current server thread as sending one of UniLogin's own system-chat feedback lines
     * (ForgeBridge.chat). Some feedback keys intentionally have no "[UniLogin]" prefix (e.g.
     * "Incorrect password."), so text matching alone cannot distinguish them from other players'
     * chat / join-leave / server messages that must stay hidden from a locked player.
     */
    private static final ThreadLocal<Integer> OWN_SYSTEM_CHAT = ThreadLocal.withInitial(() -> 0);

    public static void beginOwnSystemChat() {
        OWN_SYSTEM_CHAT.set(OWN_SYSTEM_CHAT.get() + 1);
    }

    public static void endOwnSystemChat() {
        int n = OWN_SYSTEM_CHAT.get() - 1;
        if (n <= 0) {
            OWN_SYSTEM_CHAT.remove();
        } else {
            OWN_SYSTEM_CHAT.set(n);
        }
    }

    private static boolean inOwnSystemChat() {
        Integer n = OWN_SYSTEM_CHAT.get();
        return n != null && n > 0;
    }

    /**
     * Outbound filter decision for {@code ServerCommonPacketListenerImpl.send}. Returns true when
     * the packet must be cancelled:
     * <ul>
     *   <li>pre-void join window: world-data / entity / position packets are dropped;</li>
     *   <li>locked episode: other-player metadata is dropped; player-info updates are rewritten to
     *       self-only (the original is dropped); system chat is allowed only for UniLogin's own
     *       feedback lines (all other chat/join/leave lines are dropped).</li>
     * </ul>
     * Fails open only for the filter itself (a fault must never break the vanilla network
     * pipeline); the server-side handler gates remain authoritative.
     */
    public static boolean shouldDropOutbound(ServerPlayer player, Packet<?> packet) {
        try {
            if (player == null || packet == null) {
                return false;
            }
            AuthManager rm = rm();
            if (rm == null) {
                return false;
            }
            UUID id = player.getUUID();
            if (!rm.isLocked(id)) {
                return false;
            }
            String dim = player.level() == null ? null : player.level().dimension().location().toString();
            if (rm.shouldFilterPreVoidOutbound(id, dim) && ForgeLockedPacketFilter.shouldDropPreVoid(packet)) {
                return true;
            }
            if (rm.shouldFilterLockedInfo(id)) {
                if (packet instanceof ClientboundPlayerInfoUpdatePacket update) {
                    return filterPlayerInfo(player, update);
                }
                if (packet instanceof ClientboundPlayerInfoRemovePacket) {
                    return true; // never let a locked client learn/remove player-list entries
                }
                if (packet instanceof ClientboundSystemChatPacket chat) {
                    // Our own feedback (prefixed or not) is marked on the sending thread; anything
                    // else — other players' chat, join/leave, server broadcasts — stays hidden.
                    return !(inOwnSystemChat() || isUniLoginOwned(chat.content()));
                }
                if (ForgeLockedPacketFilter.shouldDropLockedInfoLegacy(packet)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            LOG.debug("UniLogin outbound filter fault: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    /** true for UniLogin's own localized feedback lines: everything we send contains the brand. */
    private static boolean isUniLoginOwned(Component content) {
        try {
            return content != null && content.getString().contains("UniLogin");
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Rewrites a locked player's player-info update to self-only (Tab shows only the player
     * themselves). Returns true when the original must be cancelled: either it contained only other
     * players (dropped) or it was replaced by a self-only packet.
     */
    private static boolean filterPlayerInfo(ServerPlayer player, ClientboundPlayerInfoUpdatePacket update) {
        try {
            UUID self = player.getUUID();
            List<ClientboundPlayerInfoUpdatePacket.Entry> entries = update.entries();
            boolean containsSelf = false;
            for (ClientboundPlayerInfoUpdatePacket.Entry e : entries) {
                if (e != null && self.equals(e.profileId())) {
                    containsSelf = true;
                    break;
                }
            }
            if (!containsSelf) {
                return true; // entirely about other players -> drop
            }
            if (entries.size() == 1) {
                return false; // already self-only -> allow
            }
            // Rebuild as self-only using the public (actions, Collection<ServerPlayer>) constructor
            // (the Entry constructor is package-private, so a raw entry list cannot be passed).
            try {
                List<ServerPlayer> onlySelf = new ArrayList<>(1);
                onlySelf.add(player);
                player.connection.send(new ClientboundPlayerInfoUpdatePacket(update.actions(), onlySelf));
            } catch (Throwable ignored) {
                // best-effort rewrite; the original is still dropped
            }
            return true;
        } catch (Throwable t) {
            return true; // fail closed for metadata exposure
        }
    }

    /**
     * Hard freeze for locked players. Returns true when the movement packet must be cancelled
     * (position-changing packets). Look-only packets return false and flow into vanilla so
     * yaw/pitch update normally; the anchor rotation follows the camera. Any accepted position
     * beyond the epsilon is snapped back immediately (no 250ms throttle); for void the epsilon is
     * 1e-4 and the current look is preserved. Locked players without an anchor yet (storage lookup
     * window) cannot move either: position packets are dropped until the anchor exists.
     */
    public static boolean handleLockedMove(ServerPlayer player, ServerboundMovePlayerPacket packet) {
        try {
            AuthManager rm = rm();
            if (player == null || packet == null || rm == null) {
                return false;
            }
            UUID id = player.getUUID();
            // task-198 MoveGuard A (sec-auditor task-194): this handler is reached from the
            // ServerGamePacketListenerImplMixin @Inject(HEAD) BEFORE vanilla's
            // PacketUtils.ensureRunningOnSameThread(). Off the server thread (Netty), return
            // without cancelling, teleporting or mutating yaw/pitch/delta/on-ground/anchor:
            // vanilla then re-dispatches handleMovePlayer onto the server thread where this
            // guard runs again (HANDLE_NOW) and may cancel + snap. Unlocked players PASS.
            boolean onServerThread = player.getServer() != null && player.getServer().isSameThread();
            if (MoveGuardPolicy.decide(rm.isLocked(id), onServerThread) != MoveGuardPolicy.Decision.HANDLE_NOW) {
                return false;
            }
            float yaw = packet.getYRot(player.getYRot());
            float pitch = packet.getXRot(player.getXRot());
            if (!packet.hasPosition()) {
                if (packet.hasRotation()) {
                    float safeYaw = Float.isFinite(yaw) ? yaw : player.getYRot();
                    float safePitch = Float.isFinite(pitch) ? pitch : player.getXRot();
                    player.setYRot(safeYaw);
                    player.setXRot(safePitch);
                    rm.onLookPacket(id, safeYaw, safePitch); // look-only: allowed through to vanilla
                }
                return false;
            }
            double x = packet.getX(player.getX());
            double y = packet.getY(player.getY());
            double z = packet.getZ(player.getZ());
            double[] a = rm.anchor(id);
            if (a == null) {
                return true; // locked but not anchored yet: freeze position (no snap target available)
            }
            float safeYaw = Float.isFinite(yaw) ? yaw : (float) a[3];
            float safePitch = Float.isFinite(pitch) ? pitch : (float) a[4];
            if (packet.hasRotation()) {
                // Position+look packet carries a new camera angle: adopt it, never reset the view.
                // The handler is cancelled below, so apply the rotation to the server player here.
                player.setYRot(safeYaw);
                player.setXRot(safePitch);
                rm.onLookPacket(id, safeYaw, safePitch);
            }
            double eps = rm.isVoidLocked(id) ? IsolationPolicy.VOID_MOVE_EPSILON : 0.001;
            boolean moved = IsolationPolicy.movedBeyond(x, y, z, a[0], a[1], a[2], eps);
            if (moved) {
                snap(player, a, safeYaw, safePitch);
            }
            return true;
        } catch (Throwable t) {
            LOG.debug("UniLogin locked movement guard fault: {}", t.getClass().getSimpleName());
            return ForgeLoginGuard.isLocked(player);
        }
    }

    /** Immediate authoritative position correction at the anchor with the current (safe) look. */
    private static void snap(ServerPlayer player, double[] anchor, float yaw, float pitch) {
        try {
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.setDeltaMovement(Vec3.ZERO);
            player.fallDistance = 0.0F;
            player.setOnGround(true);
            player.connection.teleport(anchor[0], anchor[1], anchor[2], yaw, pitch);
        } catch (Throwable ignored) {
            // the every-tick enforcement retries on the very next tick
        }
    }

    /** Late ClientSettings handler (TAIL of handleClientInformation) refreshes locale immediately. */
    public static void onClientSettings(ServerPlayer player) {
        try {
            AuthManager rm = rm();
            if (player != null && rm != null) {
                rm.onLocaleUpdate(player.getUUID(), player.getLanguage());
            }
        } catch (Throwable ignored) {
            // never break vanilla settings handling
        }
    }

    /**
     * A locked player's interaction packet was denied centrally in shouldHandleMessage (netty
     * thread). Schedule the authoritative block/inventory resync on the server thread so client
     * prediction never leaves a ghost hole/block/item.
     */
    public static void onDeniedPacket(ServerPlayer player, Packet<?> packet) {
        try {
            if (player == null || packet == null) {
                return;
            }
            if (packet instanceof ServerboundPlayerActionPacket action) {
                schedule(player, () -> ForgeEvents.resyncBlock(player, action.getPos()));
            } else if (packet instanceof ServerboundUseItemOnPacket use) {
                schedule(player, () -> {
                    BlockHitResult hit = use.getHitResult();
                    if (hit != null) {
                        ForgeEvents.resyncBlock(player, hit.getBlockPos());
                    }
                    ForgeEvents.resyncInventory(player);
                });
            } else if (packet instanceof ServerboundUseItemPacket || packet instanceof ServerboundInteractPacket) {
                schedule(player, () -> ForgeEvents.resyncInventory(player));
            }
        } catch (Throwable ignored) {
            // best-effort ghost protection; the cancel is authoritative
        }
    }

    private static void schedule(ServerPlayer player, Runnable task) {
        try {
            if (player.getServer() != null) {
                player.getServer().execute(task);
            }
        } catch (Throwable ignored) {
            // server shutting down
        }
    }

    /** [H-01] True while outbound signed player chat must be suppressed before nextChatIndex++. */
    public static boolean shouldFilterLockedInfo(ServerPlayer player) {
        try {
            if (player == null) {
                return false;
            }
            AuthManager rm = rm();
            return rm != null && rm.shouldFilterLockedInfo(player.getUUID());
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * [H-01] Intercepts disallowed signed commands on the server thread AFTER vanilla has already
     * applied {@code unpackAndApplyLastSeen}, preserving the signed chat validation chain.
     */
    public static boolean shouldBlockLockedCommand(ServerPlayer player, String rawCommand) {
        try {
            AuthManager rm = rm();
            if (player == null || ForgeEvents.isFakePlayer(player) || rm == null) {
                return false;
            }
            if (!rm.isLocked(player.getUUID())) {
                return false;
            }
            if (ForgeEvents.isCommandAllowedWhileLocked(rm.config(), rawCommand)) {
                return false;
            }
            rm.sendLocalized(player.getUUID(), "unilogin.error.command_not_allowed");
            return true;
        } catch (Throwable t) {
            LOG.debug("UniLogin signed command guard fault: {}", t.getClass().getSimpleName());
            return ForgeLoginGuard.isLocked(player);
        }
    }
}
