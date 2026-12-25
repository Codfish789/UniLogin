package io.github.codfish789.unilogin.core.isolation;

import java.util.Locale;
import java.util.UUID;

/**
 * Pure policy for task-43 unauthenticated isolation modes.
 *
 * <ul>
 *   <li>{@code lockdown} (default on 1.14.4): the existing in-place protection (player stays where
 *       they are, interactions/movement are blocked, world is visible).</li>
 *   <li>{@code void}: unauthenticated players are moved to the custom empty dimension
 *       {@code unilogin:void} (spectator, no terrain, per-player spread spot) until auth succeeds.
 *       <b>Not available on 1.14.4</b>: the dimension can only be defined by data-pack JSON,
 *       which 1.14.4 does not load; the runtime falls back to lockdown when the bridge reports
 *       {@code supportsVoidIsolation() == false}.</li>
 * </ul>
 *
 * The strict runtime protection options ({@code protection.safeSpawn} / {@code inventoryBackup})
 * expect to own the player's anchor/teleport and are not compatible with void isolation; when any
 * of them is enabled the effective mode falls back to {@code lockdown} (the server warns).
 */
public final class IsolationPolicy {
    private IsolationPolicy() {
    }

    public static final String MODE_LOCKDOWN = "lockdown";
    public static final String MODE_VOID = "void";
    public static final String VOID_DIMENSION = "unilogin:void";
    public static final String OVERWORLD_DIMENSION = "minecraft:overworld";

    // Per-player void spots: deterministic grid at least 512 blocks apart (players never see each
    // other), bounded well inside the vanilla world border. x/z = (index - 1024) * 512 + 0.5.
    public static final int VOID_GRID_SPACING = 512;
    public static final int VOID_GRID_CENTER = 1024;
    public static final int VOID_GRID_INDEX_MASK = 0x7FF;
    public static final double VOID_Y = 100.0;

    /** One deterministic void position (feet coordinates, block centre + 0.5). */
    public static final class VoidSpot {
        public final double x;
        public final double y;
        public final double z;

        public VoidSpot(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /** Record-style accessors kept for the ported runtime/tests. */
        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        public double z() {
            return z;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof VoidSpot)) {
                return false;
            }
            VoidSpot other = (VoidSpot) o;
            return Double.compare(x, other.x) == 0 && Double.compare(y, other.y) == 0
                    && Double.compare(z, other.z) == 0;
        }

        @Override
        public int hashCode() {
            int h = Double.hashCode(x);
            h = 31 * h + Double.hashCode(y);
            return 31 * h + Double.hashCode(z);
        }

        @Override
        public String toString() {
            return "VoidSpot[x=" + x + ", y=" + y + ", z=" + z + "]";
        }
    }

    /** case-insensitive/trim; anything other than an explicit "void" normalizes to lockdown. */
    public static String normalizeMode(String raw) {
        return raw != null && MODE_VOID.equals(raw.trim().toLowerCase(Locale.ROOT)) ? MODE_VOID : MODE_LOCKDOWN;
    }

    /** true only for an explicit valid mode value (used to warn on invalid config values). */
    public static boolean isValidMode(String raw) {
        if (raw == null) {
            return false;
        }
        String n = raw.trim().toLowerCase(Locale.ROOT);
        return MODE_VOID.equals(n) || MODE_LOCKDOWN.equals(n);
    }

    /**
     * Effective isolation mode for a new episode: void only when configured and neither
     * safeSpawn nor inventoryBackup is enabled (those runtime features own the anchor/teleport).
     */
    public static String effectiveMode(String configuredMode, boolean safeSpawnEnabled, boolean inventoryBackupEnabled) {
        if (!MODE_VOID.equals(normalizeMode(configuredMode))) {
            return MODE_LOCKDOWN;
        }
        if (safeSpawnEnabled || inventoryBackupEnabled) {
            return MODE_LOCKDOWN;
        }
        return MODE_VOID;
    }

    public static boolean voidUsable(String configuredMode, boolean safeSpawnEnabled, boolean inventoryBackupEnabled) {
        return MODE_VOID.equals(effectiveMode(configuredMode, safeSpawnEnabled, inventoryBackupEnabled));
    }

    public static boolean isVoidDimension(String dimensionId) {
        return VOID_DIMENSION.equals(dimensionId);
    }

    /**
     * Deterministic per-player void spot: same UUID -> same point; different grid cells are at least
     * 512 blocks apart in x or z (so unauthenticated players do not see each other), inside the
     * default world border and above the void floor.
     */
    public static VoidSpot voidSpot(UUID playerId) {
        long h = playerId == null ? 0L : (playerId.getMostSignificantBits() ^ playerId.getLeastSignificantBits());
        int ix = (int) (h & VOID_GRID_INDEX_MASK);
        int iz = (int) ((h >>> 11) & VOID_GRID_INDEX_MASK);
        double x = (ix - VOID_GRID_CENTER) * (double) VOID_GRID_SPACING + 0.5;
        double z = (iz - VOID_GRID_CENTER) * (double) VOID_GRID_SPACING + 0.5;
        return new VoidSpot(x, VOID_Y, z);
    }

    /**
     * Sanitized return dimension: never accept the void dimension itself (stale playerdata / crash
     * recovery must return to the overworld, never back into the void); missing/invalid -> overworld.
     */
    public static String returnDimension(String savedDim) {
        if (savedDim == null) {
            return OVERWORLD_DIMENSION;
        }
        String d = savedDim.trim();
        if (d.isEmpty() || isVoidDimension(d)) {
            return OVERWORLD_DIMENSION;
        }
        if (!d.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            return OVERWORLD_DIMENSION;
        }
        return d;
    }
}
