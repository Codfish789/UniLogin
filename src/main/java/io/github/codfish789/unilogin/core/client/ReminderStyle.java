package io.github.codfish789.unilogin.core.client;

/**
 * Pure style/timing policy for title-mode login reminders (task-40/task-78): persistent title +
 * command-only subtitle, per-second actionbar (overlay) countdown + real remaining attempts,
 * title gradient palette, countdown rounding and late-locale refresh gating. No Minecraft types
 * here so the values are unit-testable.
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
    /** task-78: the actionbar (smallest title, above the hotbar) carries Time left + Attempts left. */
    public static final long ACTIONBAR_REFRESH_MS = 1000L;

    /**
     * task-78: real remaining attempts shown on the actionbar (0..254); 0xFF/unknown and out-of-range
     * values display as 0 (only reachable after auth, when the persistent title/actionbar is cleared).
     * Both Register and Login forms display the real server-side value (3 -&gt; 2 -&gt; 1 after wrong
     * passwords; it resets only for a new episode).
     */
    public static int remainingAttemptsForDisplay(int remainingAttempts) {
        return remainingAttempts < 0 || remainingAttempts > 254 ? 0 : remainingAttempts;
    }

    /**
     * task-71/task-78: whether a client locale change must immediately re-send the whole reminder
     * group (title + subtitle + actionbar). Only an active persistent-title CHAT episode of an
     * unauthenticated player with reminders enabled is refreshed; GUI, authenticated, chat-display
     * and interval=0 sessions must never receive a title/actionbar from a late ClientSettings packet.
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

    /** Unified UI style v1 aurora gradient (title including brackets + chat prefix): teal -> sky -> indigo -> violet. */
    public static final int TITLE_FROM_RGB = 0x5EEAD4;
    public static final int TITLE_TO_RGB = 0xC084FC;
    private static final int[] TITLE_STOPS = {0x5EEAD4, 0x38BDF8, 0x818CF8, 0xC084FC};

    /**
     * Title mode is persistent + per-second countdown only when display is title-like (default for
     * unknown/missing values) and reminders are enabled (interval &gt; 0). With interval 0 the only
     * reminder is the initial chat guide; with display=chat the existing 10s chat behaviour applies.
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
