package io.github.codfish789.unilogin.core.isolation;

import java.util.Locale;
import java.util.UUID;

/**
 * Pure policy for task-43 unauthenticated isolation modes.
 *
 * <ul>
 *   <li>{@code void} (DEFAULT, 2b2t-style waiting room): unauthenticated players are moved to the
 *       custom empty dimension {@code unilogin:void} as SPECTATOR, no terrain, per-player spread
 *       spot, with movement completely frozen until auth succeeds.</li>
 *   <li>{@code lockdown} (explicit legacy option): the in-place protection (player stays where they
 *       are, interactions/movement are blocked, world is visible).</li>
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

    /** case-insensitive/trim; only an explicit "lockdown" selects legacy lockdown, everything else -> void. */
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
     * Effective isolation mode for a new episode: void is the default; explicit lockdown is kept;
     * when either safeSpawn or inventoryBackup is enabled (those runtime features own the
     * anchor/teleport) void falls back to lockdown.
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
     * Whether a locked player may change dimension from {@code fromDimension} to
     * {@code toDimension}: entering {@code unilogin:void} and returning from it are allowed,
     * while portal travel between normal dimensions remains blocked for locked players.
     */
    public static boolean allowLockedTravel(String fromDimension, String toDimension) {
        return isVoidDimension(toDimension) || isVoidDimension(fromDimension);
    }

    /**
     * Per-session locked travel policy (UX 2026-12-25: a locked player in void may not leave it).
     * A session currently in void may only travel to void; other locked sessions may only enter
     * void or take a managed return from it (the caller clears inVoid before its own return
     * teleport). Portal/command travel between normal dimensions stays blocked.
     */
    public static boolean allowSessionTravel(boolean currentlyInVoid, String fromDimension, String toDimension) {
        if (currentlyInVoid) {
            return isVoidDimension(toDimension);
        }
        return allowLockedTravel(fromDimension, toDimension);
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
     * task-197 (MoveGuard B): position epsilon of the frozen void anchor. Matches the every-tick
     * void snap tolerance in ForgeEvents.enforceLock (frozenVoid ? 1.0e-4 : 0.08) and the
     * 1.20.x Forge MoveGuardPolicy.
     */
    public static final double VOID_MOVE_EPSILON = 1.0e-4;

    /** True when a position differs from the anchor by more than {@code eps} on any axis. */
    public static boolean movedBeyond(double x, double y, double z, double anchorX, double anchorY,
                                      double anchorZ, double eps) {
        return Math.abs(x - anchorX) > eps || Math.abs(y - anchorY) > eps || Math.abs(z - anchorZ) > eps;
    }}
