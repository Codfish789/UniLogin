package io.github.codfish789.unilogin.core.client;

/**
 * Pure style/timing policy for title-mode login reminders (task-40; UX clarification 2026-12-25):
 * persistent title + command-only subtitle, per-second <b>actionbar (overlay)</b> countdown /
 * attempts refresh, title gradient palette and countdown rounding. No Minecraft types here so the
 * values are unit-testable.
 */
public final class ReminderStyle {
    private ReminderStyle() {
    }

    /** Title stay duration in ticks (~13.9 real hours at 20 tps): effectively persistent until cleared. */
    public static final int TITLE_STAY_TICKS = 1_000_000;
    public static final int TITLE_FADE_IN_TICKS = 0;
    public static final int TITLE_FADE_OUT_TICKS = 0;

    /** Actionbar (overlay) countdown/attempts refresh period: 20 ticks = 1 second. */
    public static final int ACTIONBAR_REFRESH_TICKS = 20;
    public static final long ACTIONBAR_REFRESH_MS = 1000L;

    /**
     * Legacy names retained for binary/source compatibility with earlier branches; the refreshed
     * element is the actionbar overlay, not the subtitle (the subtitle is now static command text).
     */
    @Deprecated
    public static final int SUBTITLE_REFRESH_TICKS = ACTIONBAR_REFRESH_TICKS;
    @Deprecated
    public static final long SUBTITLE_REFRESH_MS = ACTIONBAR_REFRESH_MS;

    /** Title decoration brackets (ASCII only, always present in the default font). */
    public static final int TITLE_OPEN_BRACKET_RGB = 0x38BDF8; // sky
    public static final int TITLE_CLOSE_BRACKET_RGB = 0xA78BFA; // violet

    /** Multi-stop gradient for the big title letters: teal -> cyan -> indigo -> violet. */
    public static final int TITLE_FROM_RGB = 0x5EEAD4;
    public static final int TITLE_TO_RGB = 0xC084FC;
    private static final int[] TITLE_STOPS = {0x5EEAD4, 0x67E8F9, 0x818CF8, 0xC084FC};

    /**
     * Title mode is persistent + per-second countdown only when display is title-like (default for
     * unknown/missing values) and reminders are enabled (interval &gt; 0). With interval 0 the only
     * reminder is the initial chat guide; with display=chat the existing 10s chat behaviour applies.
     */
    public static boolean persistentTitleEnabled(String display, int intervalSeconds) {
        return ClientViewPolicy.reminderUsesTitle(display) && intervalSeconds > 0;
    }

    /**
     * Late ClientSettings / language change: the active persistent reminder must be re-rendered in
     * the new locale as a whole — title, command subtitle and actionbar — not just the actionbar
     * overlay (the chat-mode countdown refresh). Only an unauthenticated CHAT-mode session whose
     * title reminder is currently shown (display=title, interval&gt;0) refreshes; GUI mode,
     * display=chat and interval=0 never start a title/actionbar on a locale change.
     */
    public static boolean shouldRefreshTitleOnLocaleChange(boolean titleShown, boolean unauthenticated,
                                                           boolean chatMode, String display, int intervalSeconds) {
        return titleShown && unauthenticated && chatMode && persistentTitleEnabled(display, intervalSeconds);
    }

    /** RGB for character {@code index} of a title of {@code length} code points; clamps out-of-range input. */
    public static int gradientRgb(int index, int length) {
        if (length <= 1) {
            return TITLE_STOPS[0];
        }
        int i = Math.max(0, Math.min(length - 1, index));
        double pos = ((double) i / (double) (length - 1)) * (TITLE_STOPS.length - 1);
        int seg = Math.min(TITLE_STOPS.length - 2, (int) Math.floor(pos));
        double t = Math.max(0.0, Math.min(1.0, pos - seg));
        return lerpRgb(TITLE_STOPS[seg], TITLE_STOPS[seg + 1], t);
    }

    private static int lerpRgb(int a, int b, double t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = (int) Math.round(ar + (br - ar) * t);
        int g = (int) Math.round(ag + (bg - ag) * t);
        int bl = (int) Math.round(ab + (bb - ab) * t);
        return (r << 16) | (g << 8) | bl;
    }

    /** Remaining whole seconds until the server-issued auth deadline (ceil; 1..3600, same as UI timer). */
    public static int remainingSeconds(long authDeadlineMs, long nowMs) {
        long ms = authDeadlineMs - nowMs;
        int sec = (int) Math.ceil(Math.max(ms, 0) / 1000.0);
        return Math.max(1, Math.min(3600, sec));
    }
}
