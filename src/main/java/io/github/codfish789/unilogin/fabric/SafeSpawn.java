package io.github.codfish789.unilogin.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.function.BiFunction;

/** Resolve a standing position without changing blocks or trusting the configured spawn height. */
final class SafeSpawn {
    private SafeSpawn() {}

    static BlockPos find(ServerLevel level) {
        BlockPos origin = level.getRespawnData().pos();
        return search(origin.getX(), origin.getZ(), (x, z) -> column(level, x, z));
    }

    /** Inspect the spawn column first, then each surrounding ring once. */
    static <T> T search(int centerX, int centerZ, BiFunction<Integer, Integer, T> check) {
        for (int radius = 0; radius <= 4; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    T hit = check.apply(centerX + dx, centerZ + dz);
                    if (hit != null) {
                        return hit;
                    }
                }
            }
        }
        return null;
    }

    private static BlockPos column(ServerLevel level, int x, int z) {
        var border = level.getWorldBorder();
        if (x < border.getMinX() || x + 1.0 > border.getMaxX()
                || z < border.getMinZ() || z + 1.0 > border.getMaxZ()) {
            return null;
        }
        // The overworld may have no loaded chunks when recovering a player from another dimension.
        int y = level.getChunk(x >> 4, z >> 4)
                .getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
        BlockPos feet = new BlockPos(x, y, z);
        BlockPos below = feet.below();
        BlockPos head = feet.above();
        if (level.isOutsideBuildHeight(below) || level.isOutsideBuildHeight(head)
                || !level.getBlockState(feet).isAir() || !level.getBlockState(head).isAir()
                || !level.getFluidState(feet).isEmpty() || !level.getFluidState(head).isEmpty()) {
            return null;
        }
        var floor = level.getBlockState(below);
        if (!floor.getFluidState().isEmpty() || !floor.isFaceSturdy(level, below, Direction.UP)
                || floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CACTUS)
                || floor.is(Blocks.CAMPFIRE) || floor.is(Blocks.SOUL_CAMPFIRE)
                || floor.is(Blocks.POWDER_SNOW) || floor.is(Blocks.WITHER_ROSE)
                || floor.is(Blocks.SWEET_BERRY_BUSH)) {
            return null;
        }
        return feet;
    }
}
