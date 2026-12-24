package io.github.codfish789.unilogin.core.isolation;

import java.util.Locale;
import java.util.UUID;

/**
 * Pure policy for unauthenticated isolation modes.
 *
 * <ul>
 *   <li>{@code void} (default): unauthenticated players are moved to the datapack dimension
 *       {@code unilogin:void} as spectators (no terrain, per-player spread spot) and their movement
 *       is hard-frozen at the spot (2b2t-style waiting server; only looking around is allowed)
 *       until authentication succeeds.</li>
 *   <li>{@code lockdown} (explicit optional legacy mode): the in-place protection (player stays
 *       where they are, interactions/movement are blocked, world is visible).</li>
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
    /** task-73: default isolation is void (missing key / invalid value fall back to void). */
    public static final String DEFAULT_MODE = MODE_VOID;
    public static final String VOID_DIMENSION = "unilogin:void";
    public static final String OVERWORLD_DIMENSION = "minecraft:overworld";

    // Per-player void spots: deterministic grid at least 512 blocks apart (players never see each
    // other), bounded well inside the vanilla world border. x/z = (index - 1024) * 512 + 0.5.
    public static final int VOID_GRID_SPACING = 512;
    public static final int VOID_GRID_CENTER = 1024;
    public static final int VOID_GRID_INDEX_MASK = 0x7FF;
    public static final double VOID_Y = 100.0;
    /** task-73: any accepted position packet beyond this epsilon is immediately snapped back. */
    public static final double VOID_MOVE_EPSILON = 1e-4;

    /** One deterministic void position (feet coordinates, block centre + 0.5). */
    public static final class VoidSpot {
        private final double x;
        private final double y;
        private final double z;

        public VoidSpot(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public double x() { return x; }
        public double y() { return y; }
        public double z() { return z; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof VoidSpot)) return false;
            VoidSpot v = (VoidSpot) o;
            return Double.compare(x, v.x) == 0 && Double.compare(y, v.y) == 0 && Double.compare(z, v.z) == 0;
        }

        @Override
        public int hashCode() {
            long bits = Double.doubleToLongBits(x);
            int h = (int) (bits ^ (bits >>> 32));
            bits = Double.doubleToLongBits(y);
            h = 31 * h + (int) (bits ^ (bits >>> 32));
            bits = Double.doubleToLongBits(z);
            h = 31 * h + (int) (bits ^ (bits >>> 32));
            return h;
        }

        @Override
        public String toString() {
            return "VoidSpot{" + x + ", " + y + ", " + z + "}";
        }
    }

    /**
     * task-73: case-insensitive/trim; only an explicit {@code "lockdown"} selects lockdown, every
     * other value (void, invalid, empty, null) normalizes to the default {@code void}.
     */
    public static String normalizeMode(String raw) {
        return raw != null && MODE_LOCKDOWN.equals(raw.trim().toLowerCase(Locale.ROOT)) ? MODE_LOCKDOWN : MODE_VOID;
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
     * task-73: movement is hard-frozen while an anchored unauthenticated player is void-isolated.
     * Look-only packets remain allowed (camera may turn), but any position change must be undone
     * immediately by the server and the client Mod clears movement input/velocity locally.
     */
    public static boolean movementFrozen(boolean anchored, boolean isolationVoidActive) {
        return anchored && isolationVoidActive;
    }

    /** task-73: true when a position differs from the anchor by more than {@code eps} on any axis. */
    public static boolean movedBeyond(double x, double y, double z, double anchorX, double anchorY,
                                      double anchorZ, double eps) {
        return Math.abs(x - anchorX) > eps || Math.abs(y - anchorY) > eps || Math.abs(z - anchorZ) > eps;
    }

    /**
     * task-76: gating for the pre-void outbound world-data filter (P1-2). True only while void
     * isolation is effectively usable (configured AND void world loaded AND not fallen back), the
     * session exists and is a live unauthenticated locked session, the player has NOT yet entered
     * void, and the player is currently in a non-void world. In every other case (explicit
     * lockdown, authenticated/returning, already in void, exempt, closed, void missing -> lockdown
     * fallback) outbound packets are untouched.
     */
    public static boolean shouldFilterPreVoidOutbound(boolean voidUsable, boolean voidWorldLoaded,
                                                      boolean sessionPresent, boolean closed,
                                                      boolean isolationVoidActive, boolean isolationVoidFailed,
                                                      boolean unauthenticatedLocked, boolean playerInVoidDimension) {
        return voidUsable && voidWorldLoaded && sessionPresent && !closed && !isolationVoidActive
                && !isolationVoidFailed && unauthenticatedLocked && !playerInVoidDimension;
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
