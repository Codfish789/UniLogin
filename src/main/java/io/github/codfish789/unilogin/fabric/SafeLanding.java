package io.github.codfish789.unilogin.fabric;

import java.util.function.BiFunction;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.border.WorldBorder;

/** Bounded, read-only landing search around the server's overworld spawn. */
final class SafeLanding {
    private static final int RADIUS = 4;

    private SafeLanding() {
    }

    static BlockPos find(ServerWorld world) {
        BlockPos spawn = world.method_3585();
        WorldBorder border = world.method_8524();
        return nearest(spawn.getX(), spawn.getZ(), (x, z) -> {
            if (!inside(x, border.getBoundWest(), border.getBoundEast())
                    || !inside(z, border.getBoundNorth(), border.getBoundSouth())) {
                return null;
            }
            return column(world, x, z);
        });
    }

    /** Search by Manhattan distance, querying at most 41 columns. Never change terrain. */
    static <T> T nearest(int x, int z, BiFunction<Integer, Integer, T> probe) {
        for (int distance = 0; distance <= RADIUS; distance++) {
            for (int dx = -distance; dx <= distance; dx++) {
                int dz = distance - Math.abs(dx);
                T hit = probe.apply(x + dx, z - dz);
                if (hit == null && dz != 0) {
                    hit = probe.apply(x + dx, z + dz);
                }
                if (hit != null) {
                    return hit;
                }
            }
        }
        return null;
    }

    static boolean inside(int cell, double min, double max) {
        return cell >= -30000000 && cell < 30000000 && cell >= min && cell + 1.0 <= max;
    }

    static boolean fitsHeight(int feet, int bottom, int height) {
        return feet > bottom && (long) feet + 1 < (long) bottom + height;
    }

    private static BlockPos column(ServerWorld world, int x, int z) {
        int height = world.getMaxBuildHeight();
        for (int y = height - 1; y >= 0; y--) {
            BlockPos ground = new BlockPos(x, y, z);
            BlockState state = world.getBlockState(ground);
            if (state.isAir() && state.getFluidState().isEmpty()) {
                continue;
            }
            if (!fitsHeight(y + 1, 0, height)) {
                return null;
            }
            return safe(world, ground, state) ? ground.up() : null;
        }
        return null;
    }

    private static boolean safe(ServerWorld world, BlockPos ground, BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.MAGMA_BLOCK || block == Blocks.CACTUS) {
            return false;
        }
        return state.getFluidState().isEmpty() && Block.isShapeFullCube(state.getCollisionShape(world, ground))
                && clear(world.getBlockState(ground.up())) && clear(world.getBlockState(ground.up().up()));
    }

    private static boolean clear(BlockState state) {
        return state.isAir() && state.getFluidState().isEmpty();
    }
}
