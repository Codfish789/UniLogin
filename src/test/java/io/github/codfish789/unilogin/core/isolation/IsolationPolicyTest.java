package io.github.codfish789.unilogin.core.isolation;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class IsolationPolicyTest {

    @Test
    void modeParsingIsCaseInsensitiveTrimmedAndDefaultsToVoid() {
        assertEquals("void", IsolationPolicy.normalizeMode("void"));
        assertEquals("void", IsolationPolicy.normalizeMode(" VOID "));
        assertEquals("void", IsolationPolicy.normalizeMode("Void"));
        assertEquals("lockdown", IsolationPolicy.normalizeMode("lockdown"));
        assertEquals("lockdown", IsolationPolicy.normalizeMode(" LOCKDOWN "));
        // task-73: the default is void; only an explicit lockdown selects lockdown. Empty/null/
        // invalid normalize to void (config parsing additionally warns for invalid values).
        assertEquals("void", IsolationPolicy.normalizeMode(""));
        assertEquals("void", IsolationPolicy.normalizeMode(null));
        assertEquals("void", IsolationPolicy.normalizeMode("banner"), "invalid -> default void");
        assertEquals("void", IsolationPolicy.DEFAULT_MODE);
        assertTrue(IsolationPolicy.isValidMode("void"));
        assertTrue(IsolationPolicy.isValidMode("LOCKDOWN"));
        assertFalse(IsolationPolicy.isValidMode("banner"));
        assertFalse(IsolationPolicy.isValidMode(""));
        assertFalse(IsolationPolicy.isValidMode(null));
    }

    @Test
    void strictProtectionOptionsFallBackToLockdown() {
        // explicit legacy lockdown always stays lockdown
        assertEquals("lockdown", IsolationPolicy.effectiveMode("lockdown", false, false));
        // void only when effective AND both anchor/teleport-owning protection options are off
        assertEquals("void", IsolationPolicy.effectiveMode("void", false, false));
        assertEquals("void", IsolationPolicy.effectiveMode(" VOID ", false, false));
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", true, false), "safeSpawn owns anchor -> lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", false, true), "inventoryBackup -> lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", true, true));
        // task-73: missing/invalid values default to void when compatible with protection options
        assertEquals("void", IsolationPolicy.effectiveMode("bogus", false, false));
        assertEquals("void", IsolationPolicy.effectiveMode(null, false, false));
        assertEquals("lockdown", IsolationPolicy.effectiveMode("bogus", true, false), "strict options still win -> lockdown");
        assertTrue(IsolationPolicy.voidUsable("void", false, false));
        assertTrue(IsolationPolicy.voidUsable("bogus", false, false));
        assertFalse(IsolationPolicy.voidUsable("void", true, false));
        assertFalse(IsolationPolicy.voidUsable("lockdown", false, false));
    }

    @Test
    void voidMovementIsHardFrozenAtAnchorAndLookOnlyNeverMoves() {
        // task-73: movement is frozen only for an anchored, void-isolated player
        assertTrue(IsolationPolicy.movementFrozen(true, true));
        assertFalse(IsolationPolicy.movementFrozen(true, false), "lockdown keeps its legacy pull-back path");
        assertFalse(IsolationPolicy.movementFrozen(false, true), "unanchored/non-locked players never freeze");
        assertFalse(IsolationPolicy.movementFrozen(false, false));
        double eps = IsolationPolicy.VOID_MOVE_EPSILON;
        // exactly at anchor / tiny float noise below epsilon -> not moved (look-only packets never move)
        assertFalse(IsolationPolicy.movedBeyond(10.0, 100.0, -20.0, 10.0, 100.0, -20.0, eps));
        assertFalse(IsolationPolicy.movedBeyond(10.0 + eps * 0.5, 100.0, -20.0, 10.0, 100.0, -20.0, eps));
        // any axis beyond epsilon (even 2*eps ~ 0.0002 blocks) is detected -> immediate snap-back
        assertTrue(IsolationPolicy.movedBeyond(10.0 + eps * 2, 100.0, -20.0, 10.0, 100.0, -20.0, eps));
        assertTrue(IsolationPolicy.movedBeyond(10.0, 100.0 + eps * 2, -20.0, 10.0, 100.0, -20.0, eps));
        assertTrue(IsolationPolicy.movedBeyond(10.0, 100.0, -20.0 - eps * 2, 10.0, 100.0, -20.0, eps));
        assertTrue(IsolationPolicy.movedBeyond(10.0, 100.0 + 0.5, -20.0, 10.0, 100.0, -20.0, eps), "jump/fly up");
        assertTrue(IsolationPolicy.movedBeyond(15.0, 100.0, -20.0, 10.0, 100.0, -20.0, eps), "WASD move");
        // elevated/wrong-dimension reset keeps the exact configured spot via the anchor comparison
        assertFalse(IsolationPolicy.movedBeyond(5000.5, 100.0, -30.5, 5000.5, 100.0, -30.5, eps));
    }

    @Test
    void voidSpotIsDeterministicBoundedAndSpreadApart() {
        UUID a = UUID.nameUUIDFromBytes("void-test-a".getBytes(StandardCharsets.UTF_8));
        UUID b = UUID.nameUUIDFromBytes("void-test-b".getBytes(StandardCharsets.UTF_8));
        IsolationPolicy.VoidSpot sa = IsolationPolicy.voidSpot(a);
        IsolationPolicy.VoidSpot sb = IsolationPolicy.voidSpot(b);
        assertEquals(sa, IsolationPolicy.voidSpot(a), "same UUID -> same spot (reconnect stable)");
        assertNotEquals(sa, sb, "different UUIDs should not share a grid cell");
        // every coordinate sits on the 512-block grid (+0.5), y is the fixed void height
        for (IsolationPolicy.VoidSpot s : new IsolationPolicy.VoidSpot[]{sa, sb}) {
            assertEquals(100.0, s.y());
            double gx = s.x() - 0.5, gz = s.z() - 0.5;
            assertEquals(0.0, gx % 512.0, 1e-9, "x on 512 grid");
            assertEquals(0.0, gz % 512.0, 1e-9, "z on 512 grid");
            assertTrue(Math.abs(s.x()) <= 1024 * 512 + 1.0, "within default world border");
            assertTrue(Math.abs(s.z()) <= 1024 * 512 + 1.0, "within default world border");
        }
        // Chebyshev separation between distinct grid cells is >= 512 blocks, so players cannot see each other.
        Set<IsolationPolicy.VoidSpot> spots = new HashSet<>();
        for (int i = 0; i < 32; i++) {
            UUID u = UUID.nameUUIDFromBytes(("void-spread-" + i).getBytes(StandardCharsets.UTF_8));
            IsolationPolicy.VoidSpot s = IsolationPolicy.voidSpot(u);
            spots.add(s);
            assertTrue(Math.max(Math.abs(sa.x() - s.x()), Math.abs(sa.z() - s.z())) >= 512.0
                    || s.equals(sa), "spot must be >=512 blocks away in x or z");
        }
        assertTrue(spots.size() >= 31, "32 UUIDs should map to distinct void spots: " + spots.size());
        assertNotNull(IsolationPolicy.voidSpot(null));
    }

    @Test
    void returnDimensionNeverAcceptsVoidAndFallsBackToOverworld() {
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension(null));
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension(""));
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension("   "));
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension("unilogin:void"), "void is never a return target");
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension(" unilogin:void "));
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension("Not A Dimension"));
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension("missing_namespace"));
        assertEquals("minecraft:the_nether", IsolationPolicy.returnDimension("minecraft:the_nether"));
        assertEquals("minecraft:the_end", IsolationPolicy.returnDimension("minecraft:the_end"));
        assertEquals("custom:sky_dim", IsolationPolicy.returnDimension("custom:sky_dim"));
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension("minecraft:overworld"));
        assertTrue(IsolationPolicy.isVoidDimension("unilogin:void"));
        assertFalse(IsolationPolicy.isVoidDimension("minecraft:overworld"));
        assertFalse(IsolationPolicy.isVoidDimension(null));
    }

    @Test
    void safeAnchorYFindsSolidGroundWithTwoPassableBlocksAbove() {
        // flat world: solid ground block at y=-61, air at y>=-60
        java.util.function.IntPredicate flatSolid = y -> y == -61;
        java.util.function.IntPredicate flatAir = y -> y >= -60;
        assertEquals(-60.0, IsolationPolicy.safeAnchorY(-60.0, -64, 320, flatSolid, flatAir), "on ground: unchanged");
        assertEquals(-60.0, IsolationPolicy.safeAnchorY(-59.6, -64, 320, flatSolid, flatAir), "slightly airborne -> ground");
        assertEquals(-60.0, IsolationPolicy.safeAnchorY(-55.0, -64, 320, flatSolid, flatAir), "mid-air -> ground below");
        assertEquals(-60.0, IsolationPolicy.safeAnchorY(-56.2, -64, 320, flatSolid, flatAir), "high mid-air -> ground below");
        // no solid column within range -> best-effort keep current Y
        assertEquals(-55.0, IsolationPolicy.safeAnchorY(-55.0, -64, 320, y -> false, flatAir), "no ground: keep Y");
        // only one passable block above (ceiling one block above ground) -> unsafe, skip
        java.util.function.IntPredicate lowCeiling = y -> y == -61 || y == -59;
        java.util.function.IntPredicate lowCeilingPassable = y -> false;
        assertEquals(-50.0, IsolationPolicy.safeAnchorY(-50.0, -64, 320, lowCeiling, lowCeilingPassable), "needs two passable blocks above");
        // out-of-range ground (>24 blocks below) is ignored
        java.util.function.IntPredicate deepGround = y -> y == -86;
        assertEquals(-60.0, IsolationPolicy.safeAnchorY(-60.0, -64, 320, deepGround, y -> y > -86), "scan is bounded to 24 blocks");
        // platform straight under feet: solid at y=70, feet at y=70.37 -> 70
        java.util.function.IntPredicate platform = y -> y == 69;
        assertEquals(70.0, IsolationPolicy.safeAnchorY(70.37, -64, 320, platform, y -> y >= 70));
        // degenerate arguments do not throw
        assertEquals(Double.NaN, IsolationPolicy.safeAnchorY(Double.NaN, -64, 320, flatSolid, flatAir));
        assertEquals(-60.0, IsolationPolicy.safeAnchorY(-60.0, -64, 320, null, flatAir));
    }

    @Test
    void preVoidOutboundFilterOnlyAppliesToUnenteredLockedVoidSessions() {
        // task-76 P1-2: filter world data only for a live, unauthenticated locked session that is
        // not yet in void, while void is usable+loaded and entry has not failed; every other state
        // passes through untouched.
        assertTrue(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, true, false));
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(false, true, true, false, false, false, true, false), "explicit lockdown / void unavailable");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, false, true, false, false, false, true, false), "void world missing");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, false, false, false, false, true, false), "no session yet / exempt");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, true, false, false, true, false), "closed session");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, true, false, true, false), "already entered void -> allow world packets");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, true, true, false), "void entry failed -> lockdown fallback");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, false, false), "authenticated -> never filter");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, true, true), "already in void dimension -> allow void data");
    }
}
