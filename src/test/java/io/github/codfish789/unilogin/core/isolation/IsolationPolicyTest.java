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
        assertEquals("void", IsolationPolicy.normalizeMode(""), "missing/empty -> default void");
        assertEquals("void", IsolationPolicy.normalizeMode(null), "null -> default void");
        assertEquals("void", IsolationPolicy.normalizeMode("banner"), "invalid -> void fallback");
        assertEquals("void", IsolationPolicy.DEFAULT_MODE);
        assertTrue(IsolationPolicy.isValidMode("void"));
        assertTrue(IsolationPolicy.isValidMode("LOCKDOWN"));
        assertFalse(IsolationPolicy.isValidMode("banner"));
        assertFalse(IsolationPolicy.isValidMode(""));
        assertFalse(IsolationPolicy.isValidMode(null));
    }

    @Test
    void strictProtectionOptionsFallBackToLockdown() {
        // explicit lockdown stays lockdown
        assertEquals("lockdown", IsolationPolicy.effectiveMode("lockdown", false, false));
        // default (void) when both anchor/teleport-owning protection options are off
        assertEquals("void", IsolationPolicy.effectiveMode("void", false, false));
        assertEquals("void", IsolationPolicy.effectiveMode(" VOID ", false, false));
        assertEquals("void", IsolationPolicy.effectiveMode(null, false, false), "missing -> void default");
        assertEquals("void", IsolationPolicy.effectiveMode("bogus", false, false), "invalid -> void default");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", true, false), "safeSpawn owns anchor -> lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", false, true), "inventoryBackup -> lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", true, true));
        assertEquals("lockdown", IsolationPolicy.effectiveMode("bogus", true, false), "invalid + strict option -> lockdown");
        assertTrue(IsolationPolicy.voidUsable("void", false, false));
        assertTrue(IsolationPolicy.voidUsable(null, false, false));
        assertFalse(IsolationPolicy.voidUsable("void", true, false));
        assertFalse(IsolationPolicy.voidUsable("lockdown", false, false));
    }

    @Test
    void hardFreezeAndPreVoidFilterGating() {
        // task-73: frozen only while anchored AND void-isolated
        assertTrue(IsolationPolicy.movementFrozen(true, true));
        assertFalse(IsolationPolicy.movementFrozen(false, true), "not anchored yet -> no freeze");
        assertFalse(IsolationPolicy.movementFrozen(true, false), "lockdown/returned -> legacy path");
        assertFalse(IsolationPolicy.movementFrozen(false, false));
        // task-73: tiny epsilon (1e-4), any axis
        assertFalse(IsolationPolicy.movedBeyond(0.5, 100, 0.5, 0.5, 100, 0.5, IsolationPolicy.VOID_MOVE_EPSILON));
        assertTrue(IsolationPolicy.movedBeyond(0.5 + 1e-3, 100, 0.5, 0.5, 100, 0.5, IsolationPolicy.VOID_MOVE_EPSILON));
        assertTrue(IsolationPolicy.movedBeyond(0.5, 100 + 1e-3, 0.5, 0.5, 100, 0.5, IsolationPolicy.VOID_MOVE_EPSILON));
        assertTrue(IsolationPolicy.movedBeyond(0.5, 100, 0.5 - 1e-3, 0.5, 100, 0.5, IsolationPolicy.VOID_MOVE_EPSILON));
        // task-76/79: pre-void outbound filter gate
        assertTrue(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, true, false));
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(false, true, true, false, false, false, true, false), "lockdown/void unusable -> no filter");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, false, true, false, false, false, true, false), "void world missing -> no filter");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, false, false, false, false, true, false), "no session yet -> runtime gate handles constructor window");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, true, false, false, true, false), "closed session");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, true, false, true, false), "already in void");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, true, true, false), "void failed -> lockdown fallback");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, false, false), "authenticated/exempt");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, true, true), "already in void dimension");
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
}
