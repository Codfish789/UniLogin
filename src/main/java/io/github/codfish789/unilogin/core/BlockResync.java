package io.github.codfish789.unilogin.core;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-authoritative prediction correction for cancelled unauthenticated interactions (UX
 * standard §4). Sends the real block state(s) and a full inventory menu sync to the acting player
 * so clients (with or without the UniLogin mod) never keep predicted "ghost" holes, ghost blocks
 * or predicted item consumption after a rejected action.
 *
 * <p>C-12 hardening: all world/inventory reads and packet sends execute strictly on the server main
 * thread and enforce both a 16-block reach bound and {@code level.hasChunkAt(pos)} so arbitrary
 * packet coordinates can never trigger synchronous chunk loading/generation or off-thread access.</p>
 */
public final class BlockResync {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    /** Maximum Euclidean distance (blocks) from player to a resynced block (C-12). */
    public static final double MAX_RESYNC_DISTANCE = 16.0;
    public static final double MAX_RESYNC_DISTANCE_SQ = MAX_RESYNC_DISTANCE * MAX_RESYNC_DISTANCE;

    private BlockResync() {
    }

    /** C-12 pure reach helper: delegates to {@link SecurityPolicies#withinBlockResyncReach}. */
    public static boolean withinReach(double px, double py, double pz, int bx, int by, int bz) {
        return SecurityPolicies.withinBlockResyncReach(px, py, pz, bx, by, bz);
    }

    private static void runOnServerThread(ServerPlayer player, Runnable task) {
        if (player == null) {
            return;
        }
        MinecraftServer srv = player.getServer();
        if (srv != null && !srv.isSameThread()) {
            srv.execute(task);
            return;
        }
        task.run();
    }

    private static void blockNow(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null || player.connection == null) {
            return;
        }
        try {
            ServerLevel level = player.serverLevel();
            if (level == null || !level.isInWorldBounds(pos)) {
                return;
            }
            if (!withinReach(player.getX(), player.getY(), player.getZ(), pos.getX(), pos.getY(), pos.getZ())) {
                return;
            }
            if (!level.hasChunkAt(pos)) {
                return;
            }
            player.connection.send(new ClientboundBlockUpdatePacket(level, pos));
        } catch (Throwable t) {
            LOG.debug("UniLogin: block resync failed ({})", t.getClass().getSimpleName());
        }
    }

    private static void inventoryNow(ServerPlayer player) {
        if (player == null || player.inventoryMenu == null) {
            return;
        }
        try {
            player.inventoryMenu.sendAllDataToRemote();
            player.inventoryMenu.broadcastChanges();
        } catch (Throwable t) {
            LOG.debug("UniLogin: inventory resync failed ({})", t.getClass().getSimpleName());
        }
    }

    /** Sends the authoritative server block state at {@code pos} to this player (main thread, bounded, loaded-chunk only). */
    public static void block(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return;
        }
        final BlockPos immutable = pos.immutable();
        runOnServerThread(player, () -> blockNow(player, immutable));
    }

    /** Full inventory menu sync to undo predicted consumption / placement / swap / drop changes. */
    public static void inventory(ServerPlayer player) {
        if (player == null) {
            return;
        }
        runOnServerThread(player, () -> inventoryNow(player));
    }

    private static void blockAndNeighborsNow(ServerPlayer player, BlockPos pos) {
        if (pos == null) {
            return;
        }
        blockNow(player, pos);
        for (Direction d : Direction.values()) {
            blockNow(player, pos.relative(d));
        }
    }

    /**
     * After a locked PlayerAction packet was cancelled: break/abort/stop actions resync the target
     * block and its vertical neighbours (ghost holes); drop/swap/release actions resync inventory.
     */
    public static void onBlockedPlayerAction(ServerPlayer player, ServerboundPlayerActionPacket.Action action, BlockPos pos) {
        if (player == null || action == null) {
            return;
        }
        final BlockPos immutable = pos == null ? null : pos.immutable();
        runOnServerThread(player, () -> {
            if (action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                    || action == ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK
                    || action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK) {
                blockNow(player, immutable);
                if (immutable != null) {
                    blockNow(player, immutable.above());
                    blockNow(player, immutable.below());
                }
            } else {
                inventoryNow(player);
            }
        });
    }

    /** After a locked block interaction (place/use) was cancelled: resync clicked/adjacent blocks + inventory. */
    public static void onBlockedInteractBlock(ServerPlayer player, BlockHitResult hit) {
        if (player == null || hit == null) {
            return;
        }
        final BlockPos clicked = hit.getBlockPos() == null ? null : hit.getBlockPos().immutable();
        final Direction side = hit.getDirection();
        runOnServerThread(player, () -> {
            blockNow(player, clicked);
            if (clicked != null && side != null) {
                blockAndNeighborsNow(player, clicked.relative(side));
            }
            inventoryNow(player);
        });
    }

    /** After a locked item use was cancelled: undo predicted consumption / charge changes. */
    public static void onBlockedInteractItem(ServerPlayer player) {
        inventory(player);
    }
}
