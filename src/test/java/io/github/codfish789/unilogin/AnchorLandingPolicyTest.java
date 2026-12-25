package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-139/143: pure tests for the anchor-landing scan ({@link IsolationPolicy#safeAnchorY}).
 * Minecraft 1.20.6's superflat ground sits at y=-61 (feet at -60.0); an airborne relock anchor
 * (e.g. knockback then /logout, or a mid-air join) must be moved to the ground block + 1 so the
 * player never lands floating and gets kicked for "moved wrongly".
 */
class AnchorLandingPolicyTest {
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;
    private static final Set<Integer> GROUND = new HashSet<>(Set.of(-61));

    private static double scan(double currentY, Set<Integer> ground, Set<Integer> passable) {
        return IsolationPolicy.safeAnchorY(currentY, MIN_Y, MAX_Y, ground::contains, passable::contains);
    }

    private static Set<Integer> airAbove(int y) {
        Set<Integer> s = new HashSet<>();
        s.add(y + 1);
        s.add(y + 2);
        return s;
    }

    @Test
    void groundedPlayerKeepsExactFeetY() {
        // standing at -60.0 on ground block -61 -> unchanged
        assertEquals(-60.0, scan(-60.0, GROUND, airAbove(-61)));
    }

    @Test
    void airborneAnchorLandsOnHighestSolidBlockBelow() {
        // y=-40 (20 blocks in the air), flat ground at -61 -> -60.0
        assertEquals(-60.0, scan(-40.0, GROUND, airAbove(-61)));
        // three blocks above the ground (y=-57.0) also resolves to the same ground
        assertEquals(-60.0, scan(-57.0, GROUND, airAbove(-61)));
        // a ledge at -45 with air above wins over the deeper floor
        Set<Integer> ledge = new HashSet<>(GROUND);
        ledge.add(-45);
        Set<Integer> passable = new HashSet<>(airAbove(-45));
        passable.addAll(airAbove(-61));
        assertEquals(-44.0, scan(-40.0, ledge, passable));
    }

    @Test
    void noSafeColumnFallsBackToCurrentY() {
        // nothing solid within 24 blocks below y=-10 -> unchanged
        assertEquals(-10.0, scan(-10.0, Set.of(-61), Set.of()));
        // a solid block whose two blocks above are blocked by another solid block is not usable
        assertEquals(-20.0, scan(-20.0, Set.of(-21, -20, -19), Set.of()));
    }

    @Test
    void badInputIsReturnedUnchanged() {
        assertEquals(Double.NaN, IsolationPolicy.safeAnchorY(Double.NaN, MIN_Y, MAX_Y, y -> true, y -> true));
        assertTrue(Double.isInfinite(IsolationPolicy.safeAnchorY(Double.POSITIVE_INFINITY, MIN_Y, MAX_Y, y -> true, y -> true)));
        assertEquals(5.0, IsolationPolicy.safeAnchorY(5.0, MIN_Y, MAX_Y, null, y -> true));
        assertEquals(5.0, IsolationPolicy.safeAnchorY(5.0, MIN_Y, MAX_Y, y -> true, null));
    }

    @Test
    void scanningStopsAtThe24BlockLimit() {
        // ground is 25 blocks below the anchor: out of range -> fallback (vanilla floor is lower, so
        // the current Y is preserved and the server's normal protection still applies)
        assertEquals(-36.0, scan(-36.0, Set.of(-61), airAbove(-61)));
        // ground exactly 24 blocks down (-60 - 24 = -84? use a numeric column far below minY to be
        // independent of the world floor: anchor -36 -> candidate floor -60, 24 below -> accepted)
        Set<Integer> deep = new HashSet<>(Set.of(-60));
        assertEquals(-59.0, scan(-36.0, deep, airAbove(-60)));
    }
}
