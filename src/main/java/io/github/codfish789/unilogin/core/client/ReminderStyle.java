package io.github.codfish789.unilogin.core.client;

/**
 * Pure style/timing policy for title-mode login reminders (UX standard §3): persistent
 * title/subtitle, per-second countdown refresh, title gradient palette and countdown rounding.
 * No Minecraft types here so the values are unit-testable.
 */
public final class ReminderStyle {
    private ReminderStyle() {
    }

    /** Title stay duration in ticks (~13.9 real hours at 20 tps): effectively persistent until cleared. */
    public static final int TITLE_STAY_TICKS = 1_000_000;
    public static final int TITLE_FADE_IN_TICKS = 0;
    public static final int TITLE_FADE_OUT_TICKS = 0;

    /** Legacy subtitle refresh constant (kept for source compatibility; actionbar refresh is the live path). */
    public static final int SUBTITLE_REFRESH_TICKS = 20;
    public static final long SUBTITLE_REFRESH_MS = 1000L;
    /** UX standard 2026-12-25: the actionbar (overlay message) carries Time left + Attempts left. */
    public static final int ACTIONBAR_REFRESH_TICKS = 20;
    public static final long ACTIONBAR_REFRESH_MS = 1000L;

    /**
     * Real remaining attempts shown in the actionbar (0..254); 0xFF/unknown and out-of-range values
     * display as 0 (only reachable after auth, when the persistent title/actionbar is cleared).
     */
    public static int remainingAttemptsForDisplay(int remainingAttempts) {
        return remainingAttempts < 0 || remainingAttempts > 254 ? 0 : remainingAttempts;
    }

    /**
     * Whether a client locale change must immediately re-send title + subtitle + actionbar (and
     * nothing else): only for an active persistent-title CHAT episode of an unauthenticated player
     * in title display mode with reminders enabled. GUI / authenticated / chat-display / interval=0
     * sessions must never receive title/actionbar from a late ClientSettings packet.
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
    public static final int TITLE_FROM_RGB = 0x5EEAD4;
    public static final int TITLE_TO_RGB = 0xC084FC;
    private static final int[] TITLE_STOPS = {0x5EEAD4, 0x67E8F9, 0x818CF8, 0xC084FC};

    /**
     * Title mode is persistent + per-second countdown only when display is title-like (default for
     * unknown/missing values) and reminders are enabled (interval &gt; 0). With interval 0 the only
     * reminder is the initial chat guide; with display=chat the chat reminder path applies.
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
