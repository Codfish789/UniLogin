package io.github.codfish789.unilogin.core.isolation;

import java.util.Locale;
import java.util.UUID;
import java.util.function.IntPredicate;

/**
 * Pure policy for UX_STANDARD §5 unauthenticated isolation modes.
 *
 * <ul>
 *   <li>{@code void} (default, also for missing/invalid values): unauthenticated players are moved
 *       to the custom empty dimension {@code unilogin:void} (spectator, no terrain, per-player
 *       spread spot, movement hard-frozen) until auth succeeds.</li>
 *   <li>{@code lockdown} (explicit opt-in only): in-place protection (player stays where they are,
 *       interactions/movement are blocked, world is visible).</li>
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
    public static final String DEFAULT_MODE = MODE_VOID;
    public static final String VOID_DIMENSION = "unilogin:void";
    public static final String OVERWORLD_DIMENSION = "minecraft:overworld";

    // Per-player void spots: deterministic grid at least 512 blocks apart (players never see each
    // other), bounded well inside the vanilla world border. x/z = (index - 1024) * 512 + 0.5.
    public static final int VOID_GRID_SPACING = 512;
    public static final int VOID_GRID_CENTER = 1024;
    public static final int VOID_GRID_INDEX_MASK = 0x7FF;
    public static final double VOID_Y = 100.0;

    /** One deterministic void position (feet coordinates, block centre + 0.5). */
    public record VoidSpot(double x, double y, double z) {
    }

    /** task-73: absolute movement tolerance for the hard-frozen void waiting room. */
    public static final double VOID_MOVE_EPSILON = 1.0E-4;

    /** case-insensitive/trim; only an explicit "lockdown" selects lockdown, everything else is void. */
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

    /** task-73: true when the locked player's position is hard-frozen (void isolation active). */
    public static boolean movementFrozen(boolean anchored, boolean voidActive) {
        return anchored && voidActive;
    }

    /** task-73: true when the position moved beyond {@code epsilon} from the anchor (squared distance). */
    public static boolean movedBeyond(double x, double y, double z, double ax, double ay, double az, double epsilon) {
        double dx = x - ax;
        double dy = y - ay;
        double dz = z - az;
        return dx * dx + dy * dy + dz * dz > epsilon * epsilon;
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

    /**
     * task-139/143 (anchor landing): resolve a safe anchor Y from the player's current Y by
     * scanning at most 24 blocks down the current column for the highest solid, non-liquid block
     * that has two passable blocks above it. Returns groundBlockY + 1 (superflat ground at y=-60
     * stays -60.0); an airborne relock anchor (e.g. knockback followed by /logout, or a mid-air
     * join) therefore lands on the ground instead of floating and being pulled down by vanilla's
     * "moved wrongly" kick. Falls back to currentY when there is no safe column / on bad input.
     * Void spot anchors (grid y=100) are set separately and never go through this.
     */
    public static double safeAnchorY(double currentY, int minY, int maxY,
                                     IntPredicate solidGroundAt, IntPredicate passableAt) {
        if (Double.isNaN(currentY) || Double.isInfinite(currentY) || solidGroundAt == null || passableAt == null) {
            return currentY;
        }
        int start = (int) Math.floor(currentY);
        int lower = Math.max(minY, start - 24);
        int top = Math.min(start, maxY - 3);
        for (int y = top; y >= lower; y--) {
            try {
                if (solidGroundAt.test(y) && passableAt.test(y + 1) && passableAt.test(y + 2)) {
                    return y + 1.0;
                }
            } catch (Throwable ignored) {
                // best-effort: skip a broken column and keep scanning
            }
        }
        return currentY;
    }
}