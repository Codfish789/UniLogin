package io.github.codfish789.unilogin.server;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * task-83 / sec-auditor P2-3 regression: the locked-player block resync filter used to be
 * {@code bx>=0 && by>=0 && bz>=0}, which skipped every negative X/Z coordinate and left
 * ghost holes/blocks after a rejected dig/place. Only the "unparsed" sentinel and a Y outside
 * the 1.7.10 world range (0..255) may skip; negative X/Z must resync.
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
}
