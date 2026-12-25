package io.github.codfish789.unilogin.server;

import org.junit.Test;

import java.util.function.IntPredicate;

import static org.junit.Assert.assertEquals;

/**
 * P1 audit (task-130): lock anchor must snap to safe ground top (blockY + 1) instead of the
 * player's mid-air posY (vanilla floating-too-long kick after /logout during knockback).
 */
public class SafeLockAnchorTest {

    private static IntPredicate in(final int... ys) {
        return new IntPredicate() {
            @Override
            public boolean test(int value) {
                for (int y : ys) if (y == value) return true;
                return false;
            }
        };
    }

    @Test
    public void flatGroundSnapsAirbornePlayerToGroundTop() {
        // flat world: ground at y=3, open 4..255. knocked player at y=7 (start floor 7).
        int groundY = UniLoginRuntime.findSafeGroundY(7, 0, in(3), range(4, 255));
        assertEquals(3, groundY);
        assertEquals("feet anchor = groundY + 1", 4.0, groundY + 1.0, 0.0);
    }

    @Test
    public void standingOnGroundKeepsOriginalY() {
        // normal ground: posY=4.0 -> start 4 -> first solid below/at is y=3 -> anchor 4.0 (same).
        assertEquals(3, UniLoginRuntime.findSafeGroundY(4, 0, in(3), range(4, 255)));
        // posY=4.5 slightly above ground -> snaps to 4.0 (documented landing difference).
        assertEquals(3, UniLoginRuntime.findSafeGroundY(4, 0, in(3), range(4, 255)));
    }

    @Test
    public void skipsGroundWithoutHeadroomAndFindsLowerSafeGround() {
        // y=5 solid ground but y=6/y=7 occupied -> not a valid 2-high standing space; y=3 works.
        int groundY = UniLoginRuntime.findSafeGroundY(8, 0, in(3, 5), range(4, 255).and(y -> y != 6 && y != 7));
        assertEquals(3, groundY);
    }

    @Test
    public void noGroundReturnsSentinelForFallback() {
        assertEquals(Integer.MIN_VALUE, UniLoginRuntime.findSafeGroundY(8, 0, y -> false, y -> true));
        // only solid on top blocks, open predicates false -> sentinel
        assertEquals(Integer.MIN_VALUE, UniLoginRuntime.findSafeGroundY(2, 0, in(1), y -> false));
        // start below min -> sentinel
        assertEquals(Integer.MIN_VALUE, UniLoginRuntime.findSafeGroundY(-1, 0, in(0), range(1, 255)));
    }

    private static IntPredicate range(final int lo, final int hi) {
        return new IntPredicate() {
            @Override
            public boolean test(int value) {
                return value >= lo && value <= hi;
            }
        };
    }
}
