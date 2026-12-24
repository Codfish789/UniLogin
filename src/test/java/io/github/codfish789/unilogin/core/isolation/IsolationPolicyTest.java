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
        assertEquals("void", IsolationPolicy.normalizeMode(""));
        assertEquals("void", IsolationPolicy.normalizeMode(null));
        assertEquals("void", IsolationPolicy.normalizeMode("banner"), "invalid -> void default");
        assertTrue(IsolationPolicy.isValidMode("void"));
        assertTrue(IsolationPolicy.isValidMode("LOCKDOWN"));
        assertFalse(IsolationPolicy.isValidMode("banner"));
        assertFalse(IsolationPolicy.isValidMode(""));
        assertFalse(IsolationPolicy.isValidMode(null));
    }

    @Test
    void strictProtectionOptionsFallBackToLockdown() {
        assertEquals("lockdown", IsolationPolicy.effectiveMode("lockdown", false, false));
        // void (default) only when both anchor/teleport-owning protection options are off
        assertEquals("void", IsolationPolicy.effectiveMode("void", false, false));
        assertEquals("void", IsolationPolicy.effectiveMode(" VOID ", false, false));
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", true, false), "safeSpawn owns anchor -> lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", false, true), "inventoryBackup -> lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", true, true));
        assertEquals("void", IsolationPolicy.effectiveMode("bogus", false, false), "invalid -> void default");
        assertTrue(IsolationPolicy.voidUsable("void", false, false));
        assertFalse(IsolationPolicy.voidUsable("void", true, false));
        assertFalse(IsolationPolicy.voidUsable("lockdown", false, false));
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
    void lockedTravelAllowsOnlyVoidIsolationTransitions() {
        // Forge raises EntityTravelToDimensionEvent for ServerPlayer.teleportTo as well; the
        // managed transition into unilogin:void and the return trip must never be cancelled.
        assertTrue(IsolationPolicy.allowLockedTravel("minecraft:overworld", "unilogin:void"));
        assertTrue(IsolationPolicy.allowLockedTravel("unilogin:void", "minecraft:overworld"));
        assertTrue(IsolationPolicy.allowLockedTravel("unilogin:void", "minecraft:the_nether"));
        // Portal / command travel between normal dimensions stays blocked while locked.
        assertFalse(IsolationPolicy.allowLockedTravel("minecraft:overworld", "minecraft:the_nether"));
        assertFalse(IsolationPolicy.allowLockedTravel("minecraft:overworld", "minecraft:the_end"));
        assertFalse(IsolationPolicy.allowLockedTravel(null, "minecraft:the_nether"));
        assertFalse(IsolationPolicy.allowLockedTravel("minecraft:overworld", null));
    }

    @Test
    void voidMovementIsHardFrozenAndMovedBeyondUsesTinyEpsilon() {
        assertTrue(IsolationPolicy.movementFrozen(true, true));
        assertFalse(IsolationPolicy.movementFrozen(false, true), "not anchored yet");
        assertFalse(IsolationPolicy.movementFrozen(true, false), "explicit lockdown keeps legacy behaviour");
        assertFalse(IsolationPolicy.movedBeyond(10.0, 100.0, 10.0, 10.0, 100.0, 10.0, IsolationPolicy.VOID_MOVE_EPSILON));
        assertTrue(IsolationPolicy.movedBeyond(10.001, 100.0, 10.0, 10.0, 100.0, 10.0, IsolationPolicy.VOID_MOVE_EPSILON),
                "any movement beyond 1e-4 is snapped immediately");
        assertTrue(IsolationPolicy.movedBeyond(10.0, 99.99, 10.0, 10.0, 100.0, 10.0, IsolationPolicy.VOID_MOVE_EPSILON));
        assertFalse(IsolationPolicy.movedBeyond(10.0, 100.0, 10.00005, 10.0, 100.0, 10.0, IsolationPolicy.VOID_MOVE_EPSILON));
    }

    @Test
    void preVoidOutboundFilterGateOnlyWhileLockedOutsideVoidWithUsableVoid() {
        // usable void + loaded + session present + open + locked + still in a non-void world -> filter
        assertTrue(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, false, true, false));
        // explicit lockdown / void fallback / missing void world -> never filter (world must render)
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(false, true, true, false, false, false, false, true, false));
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, false, true, false, false, false, false, true, false));
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, true, true, false),
                "void failed -> lockdown fallback, filter off");
        // already in void: filter off so void chunks/position/entities arrive normally
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, true, false, false, true, true));
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, true, false, true, false),
                "returning from void: filter off for the return teleport");
        // authenticated / exempt / closed / no session -> filter off
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, false, false, false));
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, true, false, false, false, true, false));
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, false, false, false, false, false, true, false));
        // player already physically in the void dimension -> filter off
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, false, true, true));
    }
}
