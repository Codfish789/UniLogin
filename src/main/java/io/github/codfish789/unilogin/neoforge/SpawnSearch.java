package io.github.codfish789.unilogin.neoforge;

import java.util.function.BiFunction;

final class SpawnSearch {
    private SpawnSearch() {}

    /** Inspect the spawn column first, then each surrounding ring once. */
    static <T> T find(int centerX, int centerZ, BiFunction<Integer, Integer, T> check) {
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
}
