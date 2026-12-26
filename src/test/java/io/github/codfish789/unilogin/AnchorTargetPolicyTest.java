package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-139/143 pure policy tests: safe anchor landing Y (grounded anchors / mid-air relock) and
 * the 1.21.11 movement-freeze epsilon predicate. The mob-target hardening itself is verified by the
 * real-server monster probe (NeoForge event API, cannot be loaded in pure unit tests).
 */
class AnchorTargetPolicyTest {
    @Test
    void safeAnchorYGroundsAirborneAnchorsAndKeepsGroundedOnes() {
        // superflat ground: solid at y=-61, passable above; a grounded player standing at y=-60
        // (feet in the block above the ground) stays at -60.0.
        java.util.function.IntPredicate solid = y -> y == -61;
        java.util.function.IntPredicate pass = y -> y > -61;
        assertEquals(-60.0, IsolationPolicy.safeAnchorY(-60.0, -64, 320, solid, pass));
        // airborne relock (knockback followed by /logout): anchor lands at groundY + 1 = -60.0.
        assertEquals(-60.0, IsolationPolicy.safeAnchorY(-57.4, -64, 320, solid, pass));
        // anchor already several blocks above ground still scans down (max 24) and lands.
        assertEquals(-60.0, IsolationPolicy.safeAnchorY(-40.0, -64, 320, solid, pass));
        // no solid column within range -> keep current Y (never teleport to a random block).
        assertEquals(100.0, IsolationPolicy.safeAnchorY(100.0, -64, 320, y -> false, pass));
        // too far above any solid ground (>24 blocks) -> fallback currentY.
        assertEquals(10.0, IsolationPolicy.safeAnchorY(10.0, -64, 320, y -> y == -61, pass));
        // bad input -> fallback currentY.
        assertEquals(12.0, IsolationPolicy.safeAnchorY(12.0, -64, 320, null, pass));
        assertEquals(12.0, IsolationPolicy.safeAnchorY(12.0, -64, 320, solid, null));
        assertEquals(Double.NaN, IsolationPolicy.safeAnchorY(Double.NaN, -64, 320, solid, pass));
        // two passable blocks are required above the ground (headroom check): 1-block cave fails.
        java.util.function.IntPredicate tightCave = y -> y > -61 && y < -59; // solid at -61, passable -60 only
        assertEquals(-58.5, IsolationPolicy.safeAnchorY(-58.5, -64, 320, solid, tightCave));
    }

    @Test
    void movementFreezeEpsilonStillMatchesLatestStandard() {
        // 1e-4 squared-distance epsilon from task-73/86 remains the hard-freeze threshold.
        assertEquals(1.0E-4, IsolationPolicy.VOID_MOVE_EPSILON);
        assertFalse(IsolationPolicy.movedBeyond(0, 100, 0, 0, 100, 0, IsolationPolicy.VOID_MOVE_EPSILON));
        assertTrue(IsolationPolicy.movedBeyond(0.01, 100, 0, 0, 100, 0, IsolationPolicy.VOID_MOVE_EPSILON));
    }
}
