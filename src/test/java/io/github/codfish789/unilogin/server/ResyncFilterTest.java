package io.github.codfish789.unilogin.server;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Retrofit 2026-12-25 / sec-auditor P2-3 regression: the locked-player block resync filter
 * used to be {@code bx>=0 && by>=0 && bz>=0}, which skipped every negative X/Z coordinate
 * and left ghost holes/blocks after a rejected dig/place. Only the "unparsed" sentinel and
 * a Y outside the 1.8.9 world range (0..255) may skip; negative X/Z must resync.
 */
public class ResyncFilterTest {

    @Test
    public void negativeXAndZCoordinatesAreResynced() {
        assertTrue(InboundGuard.shouldResyncBlock(-15, 64, -107));
        assertTrue(InboundGuard.shouldResyncBlock(-1, 0, -1));
        assertTrue(InboundGuard.shouldResyncBlock(-30000000, 255, -29999999));
        assertTrue(InboundGuard.shouldResyncBlock(-7, 0, -9));
        // positive coordinates keep working
        assertTrue(InboundGuard.shouldResyncBlock(0, 64, 0));
        assertTrue(InboundGuard.shouldResyncBlock(100, 63, 200));
        assertTrue(InboundGuard.shouldResyncBlock(656, 3, 326));
    }

    @Test
    public void sentinelAndOutOfRangeYAreNotResynced() {
        assertFalse(InboundGuard.shouldResyncBlock(Integer.MIN_VALUE, 64, 10));
        assertFalse(InboundGuard.shouldResyncBlock(Integer.MIN_VALUE, -1, -1));
        assertFalse(InboundGuard.shouldResyncBlock(Integer.MIN_VALUE, 0, -5));
        assertFalse(InboundGuard.shouldResyncBlock(10, -1, 10));
        assertFalse(InboundGuard.shouldResyncBlock(10, 256, 10));
        // C08 item use carries (-1,-1,-1): not a block, must not be resynced
        assertFalse(InboundGuard.shouldResyncBlock(-1, -1, -1));
        // y boundaries
        assertTrue(InboundGuard.shouldResyncBlock(-100, 0, 100));
        assertTrue(InboundGuard.shouldResyncBlock(-100, 255, 100));
    }

    @Test
    public void c08AdjacentPlacementUses188EnumFacingOffsetsAndWorldHeight() {
        // 1.8.9 EnumFacing.getFront(face): DOWN, UP, NORTH, SOUTH, WEST(-x), EAST(+x).
        int[][] expected = {
                {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}
        };
        for (int face = 0; face < 6; face++) {
            int[] a = InboundGuard.adjacentPlacement(-10, 64, -20, face);
            assertEquals("face " + face, -10 + expected[face][0], a[0]);
            assertEquals("face " + face, 64 + expected[face][1], a[1]);
            assertEquals("face " + face, -20 + expected[face][2], a[2]);
        }
        // face 255 = use item, unknown faces: no adjacent block target
        assertNull(InboundGuard.adjacentPlacement(-10, 64, -20, 255));
        assertNull(InboundGuard.adjacentPlacement(-10, 64, -20, 7));
        assertNull(InboundGuard.adjacentPlacement(-10, 64, -20, -1));
        // Y boundaries: no adjacent outside 0..255
        assertNull(InboundGuard.adjacentPlacement(-10, 255, -20, 1));
        assertNull(InboundGuard.adjacentPlacement(-10, 0, -20, 0));
        int[] up = InboundGuard.adjacentPlacement(-10, 0, -20, 1);
        assertNotNull(up);
        assertEquals(1, up[1]);
        int[] down = InboundGuard.adjacentPlacement(-10, 255, -20, 0);
        assertNotNull(down);
        assertEquals(254, down[1]);
        // negative X/Z are preserved for the adjacent coordinate too
        int[] west = InboundGuard.adjacentPlacement(-30000000, 64, -29999999, 4);
        assertEquals(-30000001, west[0]);
        assertEquals(64, west[1]);
        assertEquals(-29999999, west[2]);
    }

}
