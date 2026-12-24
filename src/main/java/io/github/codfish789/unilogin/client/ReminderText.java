package io.github.codfish789.unilogin.client;

/**
 * Pure text/geometry policy for the 1.7.10 title-mode reminder HUD (task-83 actionbar
 * retrofit). No Minecraft types so the logic is unit-testable on a plain JVM.
 *
 * <p>UX_STANDARD (2026-12-25 clarification): the big title is {@code [ Register ]} /
 * {@code [ Login ]}, the subtitle is only the command hint, and the "smallest title" is
 * the actionbar above the hotbar: {@code Time left: 119s · Attempts left: 3} with grey
 * labels and gold bold numbers. 1.7.10 has no native actionbar/title packets, so the
 * client {@code ClientHudOverlay} draws all three; a vanilla/no-mod client keeps the
 * 10-second single-line chat fallback (it cannot draw actionbars at all).</p>
 */
public final class ReminderText {

    /** 1.7.10 hotbar texture height in scaled pixels. */
    public static final int HOTBAR_HEIGHT = 22;
    /** Gap between the actionbar text baseline area and the hotbar top. */
    public static final int ACTIONBAR_GAP = 12;
    public static final int ACTIONBAR_MIN_Y = 8;
    /** Values above this are unknown (0xFF sentinel) and display as 0. */
    public static final int MAX_DISPLAY_ATTEMPTS = 254;

    private ReminderText() {
    }

    /**
     * Real server-side remainingAttempts -> actionbar value. 0xFF/unknown and out-of-range
     * values display as 0 (only reachable after authentication, when the HUD is cleared).
     */
    public static int attemptsForDisplay(int remainingAttempts) {
        return remainingAttempts < 0 || remainingAttempts > MAX_DISPLAY_ATTEMPTS ? 0 : remainingAttempts;
    }

    /** Scaled Y coordinate directly above the vanilla hotbar for the actionbar line. */
    public static int actionbarY(int scaledHeight) {
        return Math.max(ACTIONBAR_MIN_Y, scaledHeight - HOTBAR_HEIGHT - ACTIONBAR_GAP);
    }

    /**
     * Fill {@code {seconds}} / {@code {attempts}} in a localized reminder template and
     * translate {@code &} colour codes to the section sign used by the 1.7.10 font renderer.
     * Labels are grey and numbers gold+bold in the template values.
     */
    public static String format(String template, int seconds, int attempts) {
        if (template == null) {
            return "";
        }
        String s = template.replace("{seconds}", Integer.toString(Math.max(0, seconds)))
                .replace("{attempts}", Integer.toString(Math.max(0, attempts)));
        return s.replace('&', '\u00a7');
    }

    /** Subtitle is command-only (no seconds/attempts placeholders); & colour codes -> §. */
    public static String formatSubtitle(String template) {
        return template == null ? "" : template.replace('&', '\u00a7');
    }
}
