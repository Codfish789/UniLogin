package io.github.codfish789.unilogin.core;

/**
 * Pure style/timing policy for the persistent title-mode login reminders on Minecraft 1.8.9
 * (UX_STANDARD section 3). Server-side only and free of Minecraft types so the values are
 * unit-testable.
 *
 * <p>1.8.9 predates RGB chat colours, so the per-character gradient uses the 16-colour
 * palette: dark_aqua (teal) &rarr; aqua (cyan) &rarr; blue (indigo) &rarr; light_purple
 * (violet). The same classic colour palette is used for the browse brackets and the
 * colour-coded subtitle (command cyan bold, arguments grey, countdown gold bold).</p>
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

    /** Bracket accent colours (open = sky/aqua, close = violet/light_purple). */
    public static final String TITLE_OPEN_BRACKET_COLOR = "aqua";
    public static final String TITLE_CLOSE_BRACKET_COLOR = "light_purple";

    /** Discrete gradient stops from teal to violet, using palette names understood by I18n/style code. */
    private static final String[] TITLE_STOPS = {"dark_aqua", "aqua", "blue", "light_purple"};

    /**
     * Title mode is persistent + per-second countdown only when display is title-like
     * (the normalised config default) and reminders are enabled (interval &gt; 0). With
     * interval 0 the only reminder is the initial chat guide; with display=chat the
     * interval-based single-line chat reminder applies and no title is shown.
     */
    public static boolean persistentTitleEnabled(String display, int intervalSeconds) {
        return "title".equals(display) && intervalSeconds > 0;
    }

    /**
     * Palette colour name for code point {@code index} of a title word of {@code length}
     * code points (teal &rarr; cyan &rarr; indigo &rarr; violet). Out-of-range input clamps.
     */
    public static String titleColorName(int index, int length) {
        if (length <= 1) {
            return TITLE_STOPS[0];
        }
        int i = Math.max(0, Math.min(length - 1, index));
        double pos = ((double) i / (double) (length - 1)) * (TITLE_STOPS.length - 1);
        int stop = (int) Math.round(pos);
        if (stop < 0) {
            stop = 0;
        } else if (stop >= TITLE_STOPS.length) {
            stop = TITLE_STOPS.length - 1;
        }
        return TITLE_STOPS[stop];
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
