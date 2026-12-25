package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.function.IntPredicate;

import org.junit.jupiter.api.Test;

/**
 * task-139/143: safe relock anchor Y (lockdown /logout while airborne must not leave the player
 * floating, and void grid anchors must remain untouched because they are set separately).
 */
final class IsolationAnchorPolicyTest {
    @Test
    void safeAnchorYFindsSolidGroundWithTwoPassableBlocksAbove() {
        IntPredicate flatSolid = y -> y == 64;
        IntPredicate flatAir = y -> y >= 65;
        assertEquals(65.0, IsolationPolicy.safeAnchorY(65.0, -64, 320, flatSolid, flatAir), "on ground: unchanged");
        assertEquals(65.0, IsolationPolicy.safeAnchorY(65.4, -64, 320, flatSolid, flatAir), "slightly airborne -> ground");
        assertEquals(65.0, IsolationPolicy.safeAnchorY(75.0, -64, 320, flatSolid, flatAir), "mid-air -> ground below");
        assertEquals(65.0, IsolationPolicy.safeAnchorY(74.8, -64, 320, flatSolid, flatAir), "high mid-air -> ground below");
        // no solid column within range -> best-effort keep current Y
        assertEquals(70.0, IsolationPolicy.safeAnchorY(70.0, -64, 320, y -> false, flatAir), "no ground: keep Y");
        // only one passable block above a solid block (ceiling one block above ground) -> unsafe, skip
        IntPredicate lowCeiling = y -> y == 64 || y == 66;
        IntPredicate lowCeilingPassable = y -> false;
        assertEquals(80.0, IsolationPolicy.safeAnchorY(80.0, -64, 320, lowCeiling, lowCeilingPassable),
                "needs two passable blocks above");
        // out-of-range ground (>24 blocks below) is ignored
        IntPredicate deepGround = y -> y == 40;
        assertEquals(70.0, IsolationPolicy.safeAnchorY(70.0, -64, 320, deepGround, y -> y > 40),
                "scan is bounded to 24 blocks");
        // platform straight under feet: solid at y=69, feet at y=70.37 -> 70
        IntPredicate platform = y -> y == 69;
        assertEquals(70.0, IsolationPolicy.safeAnchorY(70.37, -64, 320, platform, y -> y >= 70));
    }

    @Test
    void safeAnchorYDegenerateArgumentsDoNotThrowOrInventAPosition() {
        IntPredicate flatSolid = y -> y == 64;
        IntPredicate flatAir = y -> y >= 65;
        assertEquals(Double.NaN, IsolationPolicy.safeAnchorY(Double.NaN, -64, 320, flatSolid, flatAir));
        assertEquals(Double.POSITIVE_INFINITY,
                IsolationPolicy.safeAnchorY(Double.POSITIVE_INFINITY, -64, 320, flatSolid, flatAir));
        assertEquals(65.0, IsolationPolicy.safeAnchorY(65.0, -64, 320, flatSolid, null));
        assertEquals(65.0, IsolationPolicy.safeAnchorY(65.0, -64, 320, null, flatAir));
        // predicate throwing is swallowed; later safe columns still win
        IntPredicate flaky = y -> {
            if (y == 65) {
                throw new IllegalStateException("boom");
            }
            return y == 64;
        };
        assertEquals(65.0, IsolationPolicy.safeAnchorY(65.0, -64, 320, flaky, flatAir));
    }
}
