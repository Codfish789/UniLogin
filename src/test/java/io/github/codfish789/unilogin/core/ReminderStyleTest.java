package io.github.codfish789.unilogin.core;

import org.junit.Test;

import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Unit tests for the pure 1.8.9 title-reminder style/timing policy (UX_STANDARD section 3). */
public class ReminderStyleTest {

    @Test
    public void persistentTitleOnlyForTitleDisplayAndPositiveInterval() {
        assertTrue(ReminderStyle.persistentTitleEnabled("title", 10));
        assertTrue(ReminderStyle.persistentTitleEnabled("title", 1));
        assertTrue(ReminderStyle.persistentTitleEnabled("title", 300));
        assertFalse(ReminderStyle.persistentTitleEnabled("chat", 10));
        assertFalse(ReminderStyle.persistentTitleEnabled("title", 0));
        assertFalse(ReminderStyle.persistentTitleEnabled("title", -1));
        assertFalse(ReminderStyle.persistentTitleEnabled("bogus", 10));
        assertFalse(ReminderStyle.persistentTitleEnabled(null, 10));
    }

    @Test
    public void timingMatchesPersistentTitleContract() {
        // A single TIMES(0, 1_000_000, 0) packet keeps the title visible for ~13.9h at 20 tps,
        // far beyond the 60s/120s auth window; only SUBTITLE is re-sent every second.
        assertEquals(1_000_000, ReminderStyle.TITLE_STAY_TICKS);
        assertEquals(0, ReminderStyle.TITLE_FADE_IN_TICKS);
        assertEquals(0, ReminderStyle.TITLE_FADE_OUT_TICKS);
        assertEquals(20, ReminderStyle.SUBTITLE_REFRESH_TICKS);
        assertEquals(1000L, ReminderStyle.SUBTITLE_REFRESH_MS);
    }

    @Test
    public void gradientSpansTealCyanBlueVioletAndClamps() {
        // Endpoints of the palette gradient.
        assertEquals("dark_aqua", ReminderStyle.titleColorName(0, 8));
        assertEquals("light_purple", ReminderStyle.titleColorName(7, 8));
        // Uses at least three distinct palette colours for "Register" (8 code points).
        Set<String> seen = new LinkedHashSet<String>();
        for (int i = 0; i < 8; i++) {
            seen.add(ReminderStyle.titleColorName(i, 8));
        }
        assertTrue("gradient colours: " + seen, seen.size() >= 3);
        assertTrue(seen.contains("dark_aqua"));
        assertTrue(seen.contains("light_purple"));
        // "登录" (2 code points) still maps to distinct palette endpoints.
        assertEquals("dark_aqua", ReminderStyle.titleColorName(0, 2));
        assertEquals("light_purple", ReminderStyle.titleColorName(1, 2));
        // Single code point / clamped out-of-range input never throws or returns null.
        assertEquals("dark_aqua", ReminderStyle.titleColorName(0, 1));
        assertEquals("dark_aqua", ReminderStyle.titleColorName(-5, 8));
        assertEquals("light_purple", ReminderStyle.titleColorName(99, 8));
    }

    @Test
    public void remainingSecondsCeilsAndIsMonotonic() {
        assertEquals(120, ReminderStyle.remainingSeconds(120_000L, 0L));
        assertEquals(120, ReminderStyle.remainingSeconds(120_000L, 1L)); // ceil(119.999)
        assertEquals(119, ReminderStyle.remainingSeconds(120_000L, 1_000L));
        assertEquals(1, ReminderStyle.remainingSeconds(120_000L, 119_001L));
        assertEquals(1, ReminderStyle.remainingSeconds(120_000L, 120_000L));
        assertEquals(1, ReminderStyle.remainingSeconds(120_000L, 999_999L)); // never 0 before kick
        // Monotonic non-increasing as time advances; challenge rotation does not enlarge authDeadline.
        long deadline = 77_000L;
        int prev = ReminderStyle.remainingSeconds(deadline, 0L);
        for (long now = 250L; now <= deadline; now += 250L) {
            int cur = ReminderStyle.remainingSeconds(deadline, now);
            assertTrue("monotonic at " + now, cur <= prev);
            prev = cur;
        }
        // Clamp to the contract maximum.
        assertEquals(3600, ReminderStyle.remainingSeconds(10_000_000L, 0L));
    }

    @Test
    public void actionbarAttemptsUsesRealServerCountAndUnknownSentinelIsZero() {
        // Real remainingAttempts 3 -> 2 -> 1 are shown verbatim.
        assertEquals(3, ReminderStyle.actionbarAttempts(3));
        assertEquals(2, ReminderStyle.actionbarAttempts(2));
        assertEquals(1, ReminderStyle.actionbarAttempts(1));
        assertEquals(0, ReminderStyle.actionbarAttempts(0));
        // Unknown / post-auth 0xFF sentinel, negative and other out-of-byte values never show 255.
        assertEquals(0, ReminderStyle.actionbarAttempts(0xFF));
        assertEquals(0, ReminderStyle.actionbarAttempts(255));
        assertEquals(0, ReminderStyle.actionbarAttempts(-1));
        assertEquals(254, ReminderStyle.actionbarAttempts(254));
    }
}
