package io.github.codfish789.unilogin.core.client;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ReminderStyleTest {

    @Test
    void persistentTitleOnlyForTitleDisplayAndPositiveInterval() {
        // default / any title-like value (case-insensitive) + reminders enabled -> persistent title
        assertTrue(ReminderStyle.persistentTitleEnabled("title", 10));
        assertTrue(ReminderStyle.persistentTitleEnabled("TITLE", 10));
        assertTrue(ReminderStyle.persistentTitleEnabled(" title ", 5));
        assertTrue(ReminderStyle.persistentTitleEnabled(null, 10), "missing display defaults to title");
        assertTrue(ReminderStyle.persistentTitleEnabled("unknown", 10), "invalid display falls back to title");
        // manual interval 0 disables periodic title entirely (only the initial guide remains)
        assertFalse(ReminderStyle.persistentTitleEnabled("title", 0));
        assertFalse(ReminderStyle.persistentTitleEnabled("title", -1));
        // display=chat keeps the task-38 chat reminder path, never a title
        assertFalse(ReminderStyle.persistentTitleEnabled("chat", 10));
        assertFalse(ReminderStyle.persistentTitleEnabled("CHAT", 10));
        assertFalse(ReminderStyle.persistentTitleEnabled(" chat ", 10));
    }

    @Test
    void titleGradientSpansPaletteAndClamps() {
        assertEquals(ReminderStyle.TITLE_FROM_RGB, ReminderStyle.gradientRgb(0, 8), "first letter starts at teal");
        assertEquals(ReminderStyle.TITLE_TO_RGB, ReminderStyle.gradientRgb(7, 8), "last letter ends at violet");
        int[] colors = new int[8];
        Set<Integer> distinct = new HashSet<>();
        for (int i = 0; i < colors.length; i++) {
            colors[i] = ReminderStyle.gradientRgb(i, 8);
            distinct.add(colors[i]);
            int r = (colors[i] >> 16) & 0xFF, g = (colors[i] >> 8) & 0xFF, b = colors[i] & 0xFF;
            assertTrue(r >= 0 && r <= 255 && g >= 0 && g <= 255 && b >= 0 && b <= 255, "rgb in range");
        }
        assertTrue(distinct.size() >= 5, "gradient produces multiple distinct colours: " + distinct.size());
        assertNotEquals(colors[0], colors[7]);
        // deterministic + clamping for out-of-range indices / short titles
        assertEquals(colors[3], ReminderStyle.gradientRgb(3, 8));
        assertEquals(colors[0], ReminderStyle.gradientRgb(-5, 8));
        assertEquals(colors[7], ReminderStyle.gradientRgb(99, 8));
        assertEquals(ReminderStyle.TITLE_FROM_RGB, ReminderStyle.gradientRgb(0, 1));
        assertEquals(ReminderStyle.TITLE_FROM_RGB, ReminderStyle.gradientRgb(0, 0));
        // the gradient is monotonic in the red channel here (teal -> violet), so it visibly changes across letters
        int r0 = (colors[0] >> 16) & 0xFF;
        int r7 = (colors[7] >> 16) & 0xFF;
        assertTrue(r7 > r0, "letters progress toward the end colour");
        // accent brackets have their own distinct colours
        assertNotEquals(ReminderStyle.TITLE_OPEN_BRACKET_RGB, ReminderStyle.TITLE_CLOSE_BRACKET_RGB);
        assertNotEquals(ReminderStyle.TITLE_OPEN_BRACKET_RGB, ReminderStyle.TITLE_FROM_RGB);
    }

    @Test
    void countdownUsesCeilingAndUiBounds() {
        // same formula as the GUI timer: ceil(ms/1000), clamped 1..3600
        assertEquals(50, ReminderStyle.remainingSeconds(50_000L, 0L));
        assertEquals(50, ReminderStyle.remainingSeconds(49_001L, 0L), "sub-second remainder rounds up");
        assertEquals(49, ReminderStyle.remainingSeconds(49_000L, 0L));
        assertEquals(49, ReminderStyle.remainingSeconds(48_999L, 0L));
        assertEquals(1, ReminderStyle.remainingSeconds(1L, 0L));
        assertEquals(1, ReminderStyle.remainingSeconds(0L, 0L), "expired still shows 1s until kicked");
        assertEquals(1, ReminderStyle.remainingSeconds(-5_000L, 0L));
        assertEquals(3600, ReminderStyle.remainingSeconds(10_000_000L, 0L), "clamped to UI max");
        // ticks down by exactly one per simulated second while the deadline is fixed
        long deadline = 1_000_000L;
        assertEquals(50, ReminderStyle.remainingSeconds(deadline, deadline - 50_000L));
        assertEquals(49, ReminderStyle.remainingSeconds(deadline, deadline - 49_000L));
        assertEquals(48, ReminderStyle.remainingSeconds(deadline, deadline - 48_000L));
    }

    @Test
    void timingConstantsDescribePersistentPerSecondReminder() {
        assertTrue(ReminderStyle.TITLE_STAY_TICKS >= 1_000_000, "stay is long enough for any auth timeout (max 600s)");
        assertEquals(0, ReminderStyle.TITLE_STAY_TICKS % 20);
        assertEquals(0, ReminderStyle.TITLE_FADE_IN_TICKS, "no fade-in so the title is visible immediately");
        assertEquals(0, ReminderStyle.TITLE_FADE_OUT_TICKS, "no fade-out: title must not disappear on its own");
        assertEquals(20, ReminderStyle.SUBTITLE_REFRESH_TICKS);
        assertEquals(1000L, ReminderStyle.SUBTITLE_REFRESH_MS, "actionbar refreshes every second");
        assertEquals(1000L, ReminderStyle.ACTIONBAR_REFRESH_MS, "task-69 actionbar refresh period");
        assertEquals(ReminderStyle.SUBTITLE_REFRESH_TICKS * 50L, ReminderStyle.SUBTITLE_REFRESH_MS,
                "20 ticks at vanilla 20 tps = 1 second");
        assertEquals(ReminderStyle.SUBTITLE_REFRESH_MS, ReminderStyle.ACTIONBAR_REFRESH_MS);
        assertTrue(ReminderStyle.TITLE_STAY_TICKS * 50L > 600_000L, "persists longer than max auth timeout");
    }

    @Test
    void actionbarAttemptsUseRealRemainingAttemptsAndHideUnknown() {
        // task-69: real remainingAttempts 3->2->1, 0 is shown until the kick clears the bar
        assertEquals(3, ReminderStyle.remainingAttemptsForDisplay(3));
        assertEquals(2, ReminderStyle.remainingAttemptsForDisplay(2));
        assertEquals(1, ReminderStyle.remainingAttemptsForDisplay(1));
        assertEquals(0, ReminderStyle.remainingAttemptsForDisplay(0));
        assertEquals(254, ReminderStyle.remainingAttemptsForDisplay(254));
        // 0xFF (authenticated/unknown sentinel) and invalid values never display as a fake attempt count
        assertEquals(0, ReminderStyle.remainingAttemptsForDisplay(0xFF));
        assertEquals(0, ReminderStyle.remainingAttemptsForDisplay(255));
        assertEquals(0, ReminderStyle.remainingAttemptsForDisplay(-1));
        // countdown uses the same authDeadline ceiling as the GUI timer, ticking down each second
        assertEquals(60, ReminderStyle.remainingSeconds(60_000L, 0L));
        assertEquals(59, ReminderStyle.remainingSeconds(60_000L, 1_000L));
    }

    @Test
    void localeChangeRefreshesOnlyActiveUnauthenticatedChatTitle() {
        // task-71: late ClientSettings refreshes title+subtitle+actionbar only for an active
        // persistent-title CHAT episode of an unauthenticated player in title display mode.
        assertTrue(ReminderStyle.refreshTitleOnLocaleChange(true, true, true, true, true, true));
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(false, true, true, true, true, true), "same locale -> no resend");
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, false, true, true, true, true), "authenticated -> never");
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, true, false, true, true, true), "GUI mode -> never");
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, true, true, false, true, true), "title not shown -> never start one");
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, true, true, true, false, true), "display=chat -> no title/actionbar");
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, true, true, true, true, false), "interval=0 -> no title/actionbar");
        assertFalse(ReminderStyle.refreshTitleOnLocaleChange(true, true, false, false, false, false), "chat-display + GUI/inactive");
    }
}
