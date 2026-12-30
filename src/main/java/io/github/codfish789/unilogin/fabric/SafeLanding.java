package io.github.codfish789.unilogin.fabric;

import java.util.function.BiFunction;

import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.border.WorldBorder;

/** Bounded, read-only landing search around the server's overworld spawn. */
final class SafeLanding {
    private static final int RADIUS = 4;

    private SafeLanding() {
    }

    /** Only stale player data may use spawn rescue. Never consume a row saved in isolation. */
    static boolean isRestoreTarget(String dimension) {
        return dimension != null && !dimension.trim().isEmpty()
                && !IsolationPolicy.isVoidDimension(dimension.trim());
    }

    static BlockPos find(ServerWorld world) {
        BlockPos spawn = world.getSpawnPoint().getPos();
        WorldBorder border = world.getWorldBorder();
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
        // A cold column returns the build minimum from World.getTopY. Load the bounded
        // candidate's chunk before sampling, even if the last player saved in the void.
        int y = world.getChunk(x >> 4, z >> 4)
                .sampleHeightmap(Heightmap.Type.MOTION_BLOCKING, x & 15, z & 15) + 1;
        if (!fitsHeight(y, world.getBottomY(), world.getHeight())) {
            return null;
        }
        BlockPos ground = new BlockPos(x, y - 1, z);
        return safe(world, ground, world.getBlockState(ground)) ? ground.up() : null;
    }

    private static boolean safe(ServerWorld world, BlockPos ground, BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.MAGMA_BLOCK || block == Blocks.CACTUS
                || block == Blocks.CAMPFIRE || block == Blocks.SOUL_CAMPFIRE
                || block == Blocks.SWEET_BERRY_BUSH || block == Blocks.WITHER_ROSE
                || block == Blocks.POWDER_SNOW || block == Blocks.POINTED_DRIPSTONE) {
            return false;
        }
        return state.getFluidState().isEmpty() && state.isFullCube(world, ground)
                && clear(world.getBlockState(ground.up())) && clear(world.getBlockState(ground.up().up()));
    }

    private static boolean clear(BlockState state) {
        return state.isAir() && state.getFluidState().isEmpty();
    }
}
