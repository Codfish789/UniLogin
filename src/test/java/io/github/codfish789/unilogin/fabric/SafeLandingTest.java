package io.github.codfish789.unilogin.fabric;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SafeLandingTest {
    @Test
    void persistedIsolationCoordinatesAreNeverARestoreTarget() {
        assertFalse(SafeLanding.isRestoreTarget(null));
        assertFalse(SafeLanding.isRestoreTarget(" "));
        assertFalse(SafeLanding.isRestoreTarget("unilogin:void"));
        assertFalse(SafeLanding.isRestoreTarget(" unilogin:void "));
        assertTrue(SafeLanding.isRestoreTarget("minecraft:overworld"));
        assertTrue(SafeLanding.isRestoreTarget("modpack:custom"));
    }

    @Test
    void usesSpawnFirstAndNearestSafeColumnBeforeMoreDistantTerrain() {
        assertEquals("5,-7", SafeLanding.nearest(5, -7, (x, z) -> x + "," + z));
        assertEquals("near", SafeLanding.nearest(5, -7, (x, z) -> {
            if (x == 6 && z == -7) {
                return "near";
            }
            return x == 4 && z == -8 ? "far" : null;
        }));
    }

    @Test
    void stopsWithoutGuessingWhenAllNearbyColumnsAreUnsafe() {
        Set<String> tested = new HashSet<>();
        Object none = SafeLanding.nearest(-9, 12, (x, z) -> {
            assertTrue(Math.abs(x + 9) + Math.abs(z - 12) <= 4);
            assertTrue(tested.add(x + "," + z));
            return null;
        });
        assertNull(none);
        assertEquals(41, tested.size());
    }

    @Test
    void requiresTheWholeCellInsideTheBorderAndRoomForFloorAndHead() {
        assertTrue(SafeLanding.inside(-2, -2, 2));
        assertFalse(SafeLanding.inside(-2, -1.99, 2));
        assertFalse(SafeLanding.inside(1, -2, 1.99));
        assertFalse(SafeLanding.inside(30000000, -4e7, 4e7));
        assertFalse(SafeLanding.inside(-30000001, -4e7, 4e7));
        assertFalse(SafeLanding.fitsHeight(-64, -64, 384));
        assertTrue(SafeLanding.fitsHeight(-63, -64, 384));
        assertTrue(SafeLanding.fitsHeight(318, -64, 384));
        assertFalse(SafeLanding.fitsHeight(319, -64, 384));
        assertFalse(SafeLanding.fitsHeight(255, 0, 256));
        assertFalse(SafeLanding.fitsHeight(Integer.MAX_VALUE, 0, 256));
    }
}
