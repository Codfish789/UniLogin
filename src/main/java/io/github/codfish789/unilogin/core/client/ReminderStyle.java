package io.github.codfish789.unilogin.core.client;

/**
 * Pure style/timing policy for title-mode login reminders (UX_STANDARD.md §3; task-85): persistent
 * title + command-only subtitle, per-second actionbar (overlay) countdown + real remaining attempts,
 * gradient palette, rounding and late-locale refresh gating. No Minecraft types here so every value
 * is unit-testable.
 */
public final class ReminderStyle {
    private ReminderStyle() {
    }

    /** Title stay duration in ticks (~13.9 real hours at 20 tps): effectively persistent until cleared. */
    public static final int TITLE_STAY_TICKS = 1_000_000;
    public static final int TITLE_FADE_IN_TICKS = 0;
    public static final int TITLE_FADE_OUT_TICKS = 0;

    /** Actionbar refresh period: 20 ticks = 1 second (wall-clock ms, independent of TPS lag). */
    public static final int SUBTITLE_REFRESH_TICKS = 20;
    public static final long SUBTITLE_REFRESH_MS = 1000L;
    /** task-85: the actionbar (smallest title above the hotbar) carries Time left + Attempts left. */
    public static final long ACTIONBAR_REFRESH_MS = 1000L;

    /**
     * task-85: real remaining attempts shown on the actionbar (0..254); 0xFF/unknown/out-of-range
     * display as 0. Both Register and Login forms show the real server-side value (3->2->1).
     */
    public static int remainingAttemptsForDisplay(int remainingAttempts) {
        return remainingAttempts < 0 || remainingAttempts > 254 ? 0 : remainingAttempts;
    }

    /**
     * task-71/task-85: whether a client locale change must immediately re-send the whole reminder
     * group (title + subtitle + actionbar). Only an active persistent-title episode of an
     * unauthenticated player with reminders enabled is refreshed; GUI, authenticated, chat-display
     * and interval=0 sessions never receive a title/actionbar from a late ClientSettings packet.
     */
    public static boolean refreshTitleOnLocaleChange(boolean displayLocaleChanged, boolean unauthenticated,
                                                     boolean chatMode, boolean titleShown,
                                                     boolean persistentTitleEnabled, boolean reminderEnabled) {
        return displayLocaleChanged && unauthenticated && chatMode && titleShown
                && persistentTitleEnabled && reminderEnabled;
    }

    /** Title decoration brackets (ASCII only, always present in the default font). */
    public static final int TITLE_OPEN_BRACKET_RGB = 0x38BDF8; // sky
    public static final int TITLE_CLOSE_BRACKET_RGB = 0xA78BFA; // violet

    /** Multi-stop gradient for the big title letters: teal -> cyan -> indigo -> violet. */
    private static final int[] TITLE_STOPS = {0x5EEAD4, 0x67E8F9, 0x818CF8, 0xC084FC};

    /**
     * Title mode is persistent + per-second countdown only when display is title-like (default for
     * unknown/missing values) and reminders are enabled (interval &gt; 0).
     */
    public static boolean persistentTitleEnabled(String display, int intervalSeconds) {
        return ClientViewPolicy.reminderUsesTitle(display) && intervalSeconds > 0;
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
