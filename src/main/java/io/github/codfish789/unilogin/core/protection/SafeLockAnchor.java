package io.github.codfish789.unilogin.core.protection;

import java.util.function.IntPredicate;

/**
 * Pure policy for the lockdown anchor Y (P1 task-138): when a player is re-locked while airborne
 * (e.g. zombie knockback followed by an immediate {@code /logout}), anchoring at the current
 * {@code posY} leaves them floating in mid-air. The server then forces motion=0/fallDistance=0
 * every tick, but vanilla's "floating too long" check (1.15.2 {@code ServerPlayNetHandler}:
 * 80 ticks without a block under the bounding box when flight is not allowed) kicks them.
 *
 * <p>The anchor Y is therefore taken from the ground: scan straight down the player's current
 * column for the highest <em>full solid, non-liquid</em> block that has two passable, non-liquid
 * blocks above it (room for the 1.8-high player bounding box). The anchor is {@code groundY+1}
 * (feet on top of that block). Standing on flat full-block ground yields the identical Y as
 * before, so ground behaviour is unchanged; airborne locks snap down to the landing point. If no
 * safe column exists (unloaded chunk, void, only partial blocks), callers keep the old
 * {@code posY} fallback.</p>
 */
public final class SafeLockAnchor {
    private SafeLockAnchor() {
    }

    /** Sentinel returned by {@link #findSafeGroundY} when no safe column exists. */
    public static final int NO_GROUND = Integer.MIN_VALUE;
    /** Highest block Y in Minecraft 1.15.2 (build height is 0..255). */
    public static final int MAX_Y = 255;

    /**
     * Highest {@code y} in {@code [minY, min(MAX_Y, startY)]} for which {@code ground(y)} is true
     * and both {@code open(y+1)} and {@code open(y+2)} are true. Scans downward only (never uses
     * blocks above the player's feet). Returns {@link #NO_GROUND} when nothing qualifies, when
     * the predicates are null, or when the scanned range is empty.
     */
    public static int findSafeGroundY(int startY, int minY, IntPredicate ground, IntPredicate open) {
        if (ground == null || open == null || startY < minY || minY > MAX_Y) {
            return NO_GROUND;
        }
        int top = Math.min(MAX_Y, startY);
        for (int y = top; y >= minY; y--) {
            if (ground.test(y) && open.test(y + 1) && open.test(y + 2)) {
                return y;
            }
        }
        return NO_GROUND;
    }
}
