package io.github.codfish789.unilogin.core;

/**
 * Pure style/timing policy for the persistent title-mode login reminders on Minecraft 1.8.9
 * (UX_STANDARD section 3). Server-side only and free of Minecraft types so the values are
 * unit-testable.
 *
 * <p>Vanilla UI style v2: the whole "[ Register ]" / "[ Login ]" title is one gold
 * (#FFAA00) bold run, no gradient. The subtitle is aqua command + grey arguments and
 * the actionbar is grey labels + gold numbers + dark-grey separator, all non-bold.</p>
 */
public final class ReminderStyle {

    private ReminderStyle() {
    }

    /** Title stay duration in ticks (~13.9 real hours at 20 tps): effectively persistent until cleared. */
    public static final int TITLE_STAY_TICKS = 1_000_000;
    public static final int TITLE_FADE_IN_TICKS = 0;
    public static final int TITLE_FADE_OUT_TICKS = 0;

    /** Subtitle countdown refresh period: 20 ticks = 1 second (wall-clock ms, independent of TPS lag). */
    public static final int SUBTITLE_REFRESH_TICKS = 20;
    public static final long SUBTITLE_REFRESH_MS = 1000L;

    /** Vanilla UI style v2: whole title (brackets included) is one gold (#FFAA00) bold run. */
    public static final String TITLE_COLOR_NAME = "gold";
    public static final String TITLE_OPEN_BRACKET_COLOR = TITLE_COLOR_NAME;
    public static final String TITLE_CLOSE_BRACKET_COLOR = TITLE_COLOR_NAME;

    /**
     * Title mode is persistent + per-second countdown only when display is title-like
     * (the normalised config default) and reminders are enabled (interval &gt; 0). With
     * interval 0 the only reminder is the initial chat guide; with display=chat the
     * interval-based single-line chat reminder applies and no title is shown.
     */
    public static boolean persistentTitleEnabled(String display, int intervalSeconds) {
        return "title".equals(display) && intervalSeconds > 0;
    }

    /** Kept for compatibility: vanilla v2 uses one gold colour for every title position. */
    public static String titleColorName(int index, int length) {
        return TITLE_COLOR_NAME;
    }

    /**
     * Remaining whole seconds until the server-issued auth deadline (ceil, 1..3600) - the
     * same monotonic value shown on the GUI countdown; challenge rotation never enlarges it.
     */
    public static int remainingSeconds(long authDeadlineMs, long nowMs) {
        long ms = authDeadlineMs - nowMs;
        long sec = ms <= 0L ? 1L : (ms + 999L) / 1000L;
        return (int) Math.max(1L, Math.min(3600L, sec));
    }

    /**
     * Attempts value shown on the action bar: the server's real remainingAttempts
     * (3 -&gt; 2 -&gt; 1). The post-authentication / unknown sentinel 0xFF (and negative or
     * any out-of-byte-range value) displays 0, never 255.
     */
    public static int actionbarAttempts(int remainingAttempts) {
        if (remainingAttempts < 0 || remainingAttempts >= 0xFF) {
            return 0;
        }
        return remainingAttempts;
    }
}
