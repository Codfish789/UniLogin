package io.github.codfish789.unilogin.client;

/**
 * Pure text/geometry policy for the 1.7.10 title-mode reminder HUD (task-83 actionbar
 * retrofit). No Minecraft types so the logic is unit-testable on a plain JVM.
 *
 * <p>Vanilla UI style v2 (approved 2026-12-27): the big title is {@code [ Register ]} /
 * {@code [ Login ]} as one gold ({@code #FFAA00}) bold string (brackets included, no
 * gradient); the subtitle is only the command hint and is NOT bold; the "smallest title"
 * is the actionbar: {@code Time left: 119s  ·  Attempts left: 3} with grey labels, gold
 * numbers, dark-grey separator and NO bold. 1.7.10 has no native actionbar/title packets,
 * so the client {@code ClientHudOverlay} draws all three; a vanilla/no-mod client keeps
 * the 10-second single-line chat fallback (it cannot draw actionbars at all).</p>
 *
 * <p><b>task-88 position fix</b>: the actionbar uses the native 1.20.1 overlay-message
 * reference position {@code scaledHeight - 59} (427x240 logical -> y=181, 640x360 -> 301).
 * The previous {@code sh-22-12} (=206 at 240) sat exactly on the vanilla chat last line
 * (guide / "Incorrect password." around y~199-208) and overlapped it. {@code sh-59} leaves
 * the chat line clear while staying well above the 22px hotbar (top 218 at 240).</p>
 */
public final class ReminderText {

    /** 1.7.10 hotbar texture height in scaled pixels (kept for overlap sanity checks). */
    public static final int HOTBAR_HEIGHT = 22;
    /**
     * Native 1.20.1 actionbar / overlay-message reference position: {@code sh - 59}.
     * Leaves the vanilla chat last line (about {@code sh-41..sh-32} in 1.7.10) untouched
     * and remains above the hotbar (top {@code sh-22}).
     */
    public static final int ACTIONBAR_BOTTOM_OFFSET = 59;
    /** Native vanilla chat last-line top bound (for tests/overlap checks): {@code sh - 48}. */
    public static final int CHAT_LAST_LINE_TOP_OFFSET = 48;
    public static final int ACTIONBAR_MIN_Y = 8;
    /** Values above this are unknown (0xFF sentinel) and display as 0. */
    public static final int MAX_DISPLAY_ATTEMPTS = 254;

    private ReminderText() {
    }

    /** Vanilla v2 HUD title text: {@code [ Register ]} / {@code [ Login ]} (word is localized). */
    public static String titleText(String word) {
        return "[ " + (word == null ? "" : word) + " ]";
    }

    /**
     * Real server-side remainingAttempts -> actionbar value. 0xFF/unknown and out-of-range
     * values display as 0 (only reachable after authentication, when the HUD is cleared).
     */
    public static int attemptsForDisplay(int remainingAttempts) {
        return remainingAttempts < 0 || remainingAttempts > MAX_DISPLAY_ATTEMPTS ? 0 : remainingAttempts;
    }

    /**
     * Scaled Y coordinate for the actionbar line: the native overlay-message reference
     * position {@code scaledHeight - 59} (clamped to a small non-negative minimum). It sits
     * above the vanilla chat last line and above the hotbar (task-88).
     */
    public static int actionbarY(int scaledHeight) {
        return Math.max(ACTIONBAR_MIN_Y, scaledHeight - ACTIONBAR_BOTTOM_OFFSET);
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
