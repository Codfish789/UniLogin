package io.github.codfish789.unilogin.forge;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * task-78 bridge between the server-side packet Mixin and the OS-independent UniLogin runtime.
 * Handles the PRE-VOID outbound filter gate, hard-freeze movement snap-back (look-only allowed),
 * late ClientSettings locale refresh and ghost-resync for denied interaction packets.
 */
public final class ForgeIsolationGuard {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static final int MAX_BUFFERED_INFO = 512;
    private static final UUID ZERO_UUID = new UUID(0L, 0L);

    /** task-82/93: bounded per-player buffer of other-player info packets dropped while locked. */
    private static final Map<UUID, Deque<Packet<?>>> INFO_BUFFER = new ConcurrentHashMap<>();

    private ForgeIsolationGuard() {
    }

    private static AuthManager rm() {
        return UniLoginMod.runtime();
    }

    /** P1-2: true when this outbound packet must be cancelled for a locked pre-void player. */
    public static boolean shouldFilterPreVoidOutbound(ServerPlayer player, Packet<?> packet) {
        try {
            if (player == null || packet == null) {
                return false;
            }
            AuthManager rm = rm();
            if (rm == null) {
                return false;
            }
            String dim = player.getLevel() == null ? null : player.getLevel().dimension().location().toString();
            return rm.shouldFilterPreVoidOutbound(player.getUUID(), dim) && ForgeLockedPacketFilter.shouldDrop(packet);
        } catch (Throwable t) {
            // Fail-open for the filter only: a fault must never break the vanilla network pipeline.
            LOG.debug("UniLogin pre-void outbound filter fault: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    /** P2: true while other-player info packets must be filtered/rewritten for a locked void player. */
    public static boolean shouldFilterLockedInfo(ServerPlayer player) {
        try {
            if (player == null) {
                return false;
            }
            AuthManager rm = rm();
            return rm != null && rm.shouldFilterLockedInfo(player.getUUID()) && !rm.isListSyncBypass(player.getUUID());
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ locked-info capture/replay

    public static void captureInfo(UUID playerId, Packet<?> packet) {
        if (playerId == null || packet == null) {
            return;
        }
        try {
            Deque<Packet<?>> q = INFO_BUFFER.computeIfAbsent(playerId, k -> new ArrayDeque<>());
            synchronized (q) {
                if (q.size() >= MAX_BUFFERED_INFO) {
                    q.pollFirst();
                }
                q.addLast(packet);
            }
        } catch (Throwable ignored) {
            // capture is best-effort; dropping the packet is authoritative
        }
    }

    public static List<Packet<?>> drainInfo(UUID playerId) {
        Deque<Packet<?>> q = INFO_BUFFER.remove(playerId);
        if (q == null) {
            return List.of();
        }
        synchronized (q) {
            return new ArrayList<>(q);
        }
    }

    public static void clearInfo(UUID playerId) {
        if (playerId != null) {
            INFO_BUFFER.remove(playerId);
        }
    }

    /** task-82: vanilla "X joined/left the game" system messages must not leak names while locked. */
    public static boolean isJoinLeaveSystemMessage(Packet<?> packet) {
        try {
            if (!(packet instanceof ClientboundChatPacket chat) || chat.getType() != ChatType.SYSTEM) {
                return false;
            }
            return isJoinLeaveMessage(chat.getMessage());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isJoinLeaveMessage(Component content) {
        if (!(content instanceof TranslatableComponent tc)) {
            return false;
        }
        return isJoinLeaveKey(tc.getKey());
    }

    private static boolean isJoinLeaveKey(String key) {
        return "multiplayer.player.joined".equals(key)
                || "multiplayer.player.left".equals(key)
                || "multiplayer.player.joined.renamed".equals(key);
    }

    private static boolean isDeathKey(String key) {
        return key != null && key.startsWith("death.");
    }

    /**
     * Block CHAT packets from other players and classify server chat by translation key.
     * Whispers, team chat, joins, leaves and deaths can also arrive as SYSTEM messages.
     * Keep literal UniLogin feedback and GAME_INFO action bars visible.
     */
    public static boolean shouldDropLockedChat(Packet<?> packet) {
        try {
            if (!(packet instanceof ClientboundChatPacket chat)) {
                return false;
            }
            ChatType type = chat.getType();
            if (type == ChatType.CHAT) {
                UUID sender = chat.getSender();
                if (sender != null && !ZERO_UUID.equals(sender)) {
                    return true;
                }
            }
            if (type == ChatType.SYSTEM || type == ChatType.CHAT) {
                Component message = chat.getMessage();
                if (message instanceof TranslatableComponent tc) {
                    String key = tc.getKey();
                    return isJoinLeaveKey(key) || isDeathKey(key)
                            || "commands.message.display.incoming".equals(key)
                            || "chat.type.team.text".equals(key);
                }
            }
            return false;
        } catch (Throwable ignored) {
            // best-effort classification: never drop if uncertain
            return false;
        }
    }

    /**
     * task-78 hard freeze for locked players. Returns true when the movement packet must be
     * cancelled (position-changing packets). Look-only packets return false and flow into vanilla
     * so yaw/pitch update normally; the anchor rotation follows the camera. Any accepted position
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
            // task-196: HEAD hooks call this on the Netty thread before ensureRunningOnSameThread.
            // Never mutate/teleport/cancel off-thread: return false so vanilla re-dispatches to
            // the server thread, where the mixin calls this guard again.
            final net.minecraft.server.MinecraftServer srv = player.getServer();
            final boolean onServerThread = srv != null && srv.isSameThread();
            if (!MoveGuardPolicy.mayHandleOnCurrentThread(onServerThread)) {
                return false;
            }
            UUID id = player.getUUID();
            if (!rm.isLocked(id)) {
                return false;
            }
            float yaw = packet.getYRot(player.getYRot());
            float pitch = packet.getXRot(player.getXRot());
            if (!packet.hasPosition()) {
                if (packet.hasRotation()) {
                    rm.onLookPacket(id, yaw, pitch); // look-only: allowed through to vanilla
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
                rm.onLookPacket(id, safeYaw, safePitch);
            }
            double eps = rm.isVoidLocked(id) ? IsolationPolicy.VOID_MOVE_EPSILON : 0.001;
            boolean moved = IsolationPolicy.movedBeyond(x, y, z, a[0], a[1], a[2], eps);
            if (MoveGuardPolicy.shouldSnap(onServerThread, moved)) {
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

    /** task-78: late ClientSettings handler (TAIL of handleClientInformation) refreshes locale. */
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

    /** Denied block action: resync the real block state(s) + inventory so no ghost hole remains. */
    public static void onBlockedPlayerAction(ServerPlayer player, ServerboundPlayerActionPacket packet) {
        try {
            if (player != null && packet != null) {
                ForgeEvents.resyncBlock(player, packet.getPos());
                ForgeEvents.resyncInventory(player);
            }
        } catch (Throwable ignored) {
            // best-effort ghost protection; the cancel is authoritative
        }
    }

    /** Denied block use/place: resync the clicked block + neighbours + inventory. */
    public static void onBlockedUseItemOn(ServerPlayer player, ServerboundUseItemOnPacket packet) {
        try {
            if (player != null && packet != null) {
                BlockHitResult hit = packet.getHitResult();
                if (hit != null) {
                    ForgeEvents.resyncBlock(player, hit.getBlockPos());
                }
                ForgeEvents.resyncInventory(player);
            }
        } catch (Throwable ignored) {
            // best-effort ghost protection
        }
    }

    /** Denied item use / entity interact: resync the inventory (to undo any predicted use). */
    public static void onBlockedInventory(ServerPlayer player) {
        try {
            if (player != null) {
                ForgeEvents.resyncInventory(player);
            }
        } catch (Throwable ignored) {
            // best-effort ghost protection
        }
    }

    public static void onBlockedInteract(ServerPlayer player, ServerboundInteractPacket packet) {
        onBlockedInventory(player);
    }
}
