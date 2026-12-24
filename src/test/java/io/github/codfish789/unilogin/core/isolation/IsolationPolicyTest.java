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
        // P0 2026-12-25: void is the default; only an explicit "lockdown" opts out.
        assertEquals("void", IsolationPolicy.normalizeMode(""), "empty -> void default");
        assertEquals("void", IsolationPolicy.normalizeMode(null), "missing -> void default");
        assertEquals("void", IsolationPolicy.normalizeMode("banner"), "invalid -> void default");
        assertTrue(IsolationPolicy.isValidMode("void"));
        assertTrue(IsolationPolicy.isValidMode("LOCKDOWN"));
        assertFalse(IsolationPolicy.isValidMode("banner"));
        assertFalse(IsolationPolicy.isValidMode(""));
        assertFalse(IsolationPolicy.isValidMode(null));
    }

    @Test
    void strictProtectionOptionsFallBackToLockdown() {
        // P0 2026-12-25: default (null / missing / invalid) is void; lockdown is explicit only.
        assertEquals("void", IsolationPolicy.effectiveMode(null, false, false), "default is void");
        assertEquals("void", IsolationPolicy.effectiveMode("", false, false), "missing value is void");
        assertEquals("void", IsolationPolicy.effectiveMode("bogus", false, false), "invalid falls back to void default");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("lockdown", false, false));
        assertEquals("lockdown", IsolationPolicy.effectiveMode(" LOCKDOWN ", false, false), "explicit lockdown honoured");
        // void (default or explicit) only when both anchor/teleport-owning protection options are off
        assertEquals("void", IsolationPolicy.effectiveMode("void", false, false));
        assertEquals("void", IsolationPolicy.effectiveMode(" VOID ", false, false));
        assertEquals("lockdown", IsolationPolicy.effectiveMode(null, true, false), "safeSpawn owns anchor -> lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", true, false), "safeSpawn owns anchor -> lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", false, true), "inventoryBackup -> lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", true, true));
        assertEquals("lockdown", IsolationPolicy.effectiveMode("lockdown", true, true), "explicit lockdown stays lockdown");
        assertTrue(IsolationPolicy.voidUsable(null, false, false), "default effective mode is void");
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
    void preVoidOutboundFilterOnlyArmsForLockedPlayerBeforeVoidEntry() {
        // void usable + void world loaded + live session + unauthenticated in overworld, not yet in void
        assertTrue(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, true, false),
                "default void join window must filter overworld data");
        // once isolationVoidActive is set (void entry), filter is off -> void data flows
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, true, false, true, false));
        // void dimension missing -> lockdown fallback, no filtering
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, false, true, false, false, false, true, false));
        // void not usable (explicit lockdown or conflicting protection) -> no filtering
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(false, true, true, false, false, false, true, false));
        // no session / closed session -> no filtering
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, false, false, false, false, true, false));
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, true, false, false, true, false));
        // void entry failed -> lockdown fallback, stop filtering
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, true, true, false));
        // authenticated / exempt / returning player -> never filtered
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, false, false));
        // already physically in the void dimension -> never filtered
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, true, true));
    }
}
