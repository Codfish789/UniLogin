package io.github.codfish789.unilogin.core;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-authoritative prediction correction for cancelled unauthenticated interactions (UX
 * standard §4). Sends the real block state(s) and a full inventory menu sync to the acting player
 * so clients (with or without the UniLogin mod) never keep predicted "ghost" holes, ghost blocks
 * or predicted item consumption after a rejected action.
 */
public final class BlockResync {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    private BlockResync() {
    }

    /** Sends the authoritative server block state at {@code pos} to this player. */
    public static void block(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return;
        }
        try {
            player.connection.send(new ClientboundBlockUpdatePacket(player.serverLevel(), pos));
        } catch (Throwable t) {
            LOG.debug("UniLogin: block resync failed ({})", t.getClass().getSimpleName());
        }
    }

    /** Full inventory menu sync to undo predicted consumption / placement / swap / drop changes. */
    public static void inventory(ServerPlayer player) {
        if (player == null) {
            return;
        }
        try {
            player.inventoryMenu.sendAllDataToRemote();
            player.inventoryMenu.broadcastChanges();
        } catch (Throwable t) {
            LOG.debug("UniLogin: inventory resync failed ({})", t.getClass().getSimpleName());
        }
    }

    private static void blockAndNeighbors(ServerPlayer player, BlockPos pos) {
        if (pos == null) {
            return;
        }
        block(player, pos);
        for (Direction d : Direction.values()) {
            block(player, pos.relative(d));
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
        if (action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                || action == ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK
                || action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK) {
            block(player, pos);
            if (pos != null) {
                block(player, pos.above());
                block(player, pos.below());
            }
        } else {
            inventory(player);
        }
    }

    /** After a locked block interaction (place/use) was cancelled: resync clicked/adjacent blocks + inventory. */
    public static void onBlockedInteractBlock(ServerPlayer player, BlockHitResult hit) {
        if (player == null || hit == null) {
            return;
        }
        BlockPos clicked = hit.getBlockPos();
        block(player, clicked);
        Direction side = hit.getDirection();
        if (side != null) {
            blockAndNeighbors(player, clicked.relative(side));
        }
        inventory(player);
    }

    /** After a locked item use was cancelled: undo predicted consumption / charge changes. */
    public static void onBlockedInteractItem(ServerPlayer player) {
        inventory(player);
    }
}
