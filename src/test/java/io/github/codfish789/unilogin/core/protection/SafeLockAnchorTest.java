package io.github.codfish789.unilogin.core.protection;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.Set;
import java.util.function.IntPredicate;

import org.junit.jupiter.api.Test;

/**
 * P1 task-138: ground-safe lockdown anchor scan. Pure Java; the Forge bridge supplies the real
 * block predicates (full 1x1x1 collision cube, solid non-liquid ground; non-solid non-liquid and
 * empty collision above). These tests pin the downward-only scan, the two-passable-blocks rule
 * and the no-safe-column sentinel.
 */
class SafeLockAnchorTest {
    /** Solid full ground only where the set contains the Y; everything else air. */
    private static IntPredicate groundAt(final Set<Integer> ys) {
        return new IntPredicate() {
            @Override
            public boolean test(int y) {
                return ys.contains(y);
            }
        };
    }

    /** Air everywhere except the blocked Ys (blocks at those positions are solid). */
    private static IntPredicate openExcept(final Set<Integer> blocked) {
        return new IntPredicate() {
            @Override
            public boolean test(int y) {
                return y >= 0 && y <= SafeLockAnchor.MAX_Y && !blocked.contains(y);
            }
        };
    }

    @Test
    void flatGroundStandingKeepsTheSameY() {
        Set<Integer> ground = new HashSet<>();
        ground.add(63);
        Set<Integer> blocked = new HashSet<>(ground);
        // Standing at posY=64.0: floor=64 -> scans 64 (air), 63 (ground) with 64/65 open -> 63.
        assertEquals(63, SafeLockAnchor.findSafeGroundY(64, 0, groundAt(ground), openExcept(blocked)));
        // Feet at 64.2 / 64.9 (still floor 64) -> same ground top 63 -> anchor 64.0.
        assertEquals(64.0, SafeLockAnchor.findSafeGroundY(64, 0, groundAt(ground), openExcept(blocked)) + 1.0);
    }

    @Test
    void airbornePlayerSnapsDownToTheHighestGroundBelow() {
        Set<Integer> ground = new HashSet<>();
        ground.add(63);
        ground.add(70); // a platform five blocks above the floor (e.g. roof / ledge)
        Set<Integer> blocked = new HashSet<>(ground);
        // Knockback mid-air at posY=68.4: floor=68 -> 68 air, 67 air, 66 air, 65 air, 64 air, 63 ground.
        assertEquals(63, SafeLockAnchor.findSafeGroundY(68, 0, groundAt(ground), openExcept(blocked)));
        // Above the platform: floor(72.7)=72 -> highest ground below is 70 (not 63).
        assertEquals(70, SafeLockAnchor.findSafeGroundY(72, 0, groundAt(ground), openExcept(blocked)));
        // Anchor = groundY + 1 (feet on the block top).
        assertEquals(71.0, SafeLockAnchor.findSafeGroundY(72, 0, groundAt(ground), openExcept(blocked)) + 1.0);
    }

    @Test
    void needsTwoPassableBlocksAboveGroundAndNeverScansUpwards() {
        Set<Integer> ground = new HashSet<>();
        ground.add(70);
        Set<Integer> blocked = new HashSet<>();
        blocked.add(70);
        blocked.add(72); // ceiling at y=72: only one passable block (71) above the ground -> not safe
        assertEquals(SafeLockAnchor.NO_GROUND, SafeLockAnchor.findSafeGroundY(75, 0, groundAt(ground), openExcept(blocked)),
                "ground with a low ceiling (only 1 passable block) is not a safe standing surface");
        // Remove the ceiling -> the same column is safe.
        blocked.remove(72);
        assertEquals(70, SafeLockAnchor.findSafeGroundY(75, 0, groundAt(ground), openExcept(blocked)));
        // Ground above the player's feet is never considered (downward-only scan).
        Set<Integer> above = new HashSet<>();
        above.add(80);
        assertEquals(SafeLockAnchor.NO_GROUND,
                SafeLockAnchor.findSafeGroundY(64, 0, groundAt(above), openExcept(new HashSet<Integer>())));
    }

    @Test
    void noSafeColumnReturnsSentinelAndBoundsAreRespected() {
        Set<Integer> none = new HashSet<>();
        assertEquals(SafeLockAnchor.NO_GROUND, SafeLockAnchor.findSafeGroundY(64, 0, groundAt(none), openExcept(none)),
                "void/unloaded column -> fallback sentinel (caller keeps raw posY)");
        // minY above the ground -> no safe column.
        Set<Integer> ground = new HashSet<>();
        ground.add(10);
        assertEquals(SafeLockAnchor.NO_GROUND, SafeLockAnchor.findSafeGroundY(64, 20, groundAt(ground), openExcept(ground)));
        // Negative start Y / inverted range / null predicates -> sentinel.
        assertEquals(SafeLockAnchor.NO_GROUND, SafeLockAnchor.findSafeGroundY(-1, 0, groundAt(ground), openExcept(ground)));
        assertEquals(SafeLockAnchor.NO_GROUND, SafeLockAnchor.findSafeGroundY(10, 20, groundAt(ground), openExcept(ground)));
        assertEquals(SafeLockAnchor.NO_GROUND, SafeLockAnchor.findSafeGroundY(64, 0, null, openExcept(ground)));
        assertEquals(SafeLockAnchor.NO_GROUND, SafeLockAnchor.findSafeGroundY(64, 0, groundAt(ground), null));
        // startY above build height is clamped to 255; ground at 200 with open 201.. is found.
        Set<Integer> high = new HashSet<>();
        high.add(200);
        assertEquals(200, SafeLockAnchor.findSafeGroundY(300, 0, groundAt(high), openExcept(high)));
        // A ground block exactly at the feet (posY on the block top, floor == groundY) still maps to
        // groundY+1 == posY (standing unchanged).
        Set<Integer> feet = new HashSet<>();
        feet.add(64);
        assertEquals(64, SafeLockAnchor.findSafeGroundY(64, 0, groundAt(feet), openExcept(feet)));
    }
}
