package io.github.codfish789.unilogin.core;

/**
 * Pure UX/state policy shared by the 1.12.2 server runtime, client runtime and unit tests
 * (docs/UX_STANDARD.md post-preview delta). No Minecraft types: the exact same decisions
 * are exercised off-line by {@code UxPolicyTest}.
 */
public final class UxPolicy {

    /** chatReminderIntervalSeconds &gt; 0 enables periodic reminders (0 = only the first guide). */
    public static boolean remindersEnabled(int intervalSeconds) {
        return intervalSeconds > 0;
    }

    /**
     * Risk-free display selector: trimmed/case-insensitive "chat" selects chat lines;
     * anything else (including "title", missing or invalid values) uses the title display.
     */
    public static boolean reminderUsesTitle(String display) {
        return display == null || !"chat".equalsIgnoreCase(display.trim());
    }

    /** Persistent title mode: title display AND reminders enabled. */
    public static boolean titleMode(String display, int intervalSeconds) {
        return remindersEnabled(intervalSeconds) && reminderUsesTitle(display);
    }

    /** Chat reminder mode: chat display AND reminders enabled. */
    public static boolean chatMode(String display, int intervalSeconds) {
        return remindersEnabled(intervalSeconds) && !reminderUsesTitle(display);
    }

    /**
     * Initial chat guide selection. On the REGISTER form the /register guide is always used,
     * also after switching GUI → chat (never guide an unregistered player to /login).
     */
    public static String chatGuideKey(boolean registerForm, boolean chatModeSwitch) {
        if (registerForm) {
            return "unilogin.chat.guide.register";
        }
        return chatModeSwitch ? "unilogin.chat.guide.chatMode" : "unilogin.chat.guide.login";
    }

    /** How much chat feedback a /logout relock produces (at most one line). */
    public static final int LOGOUT_NONE = 0;
    public static final int LOGOUT_WINDOW_BUTTON = 1;
    public static final int LOGOUT_USAGE_HINT = 2;

    public static int logoutChat(boolean compatibleClient, boolean guiMode) {
        if (compatibleClient) {
            return guiMode ? LOGOUT_NONE : LOGOUT_WINDOW_BUTTON;
        }
        return LOGOUT_USAGE_HINT;
    }

    /**
     * Overall authDeadline policy: adopt {@code now + remainingSeconds} when there is no live
     * deadline (initial Challenge / REAUTH / expired), otherwise take the earlier of the
     * existing deadline and the server snapshot. A rotated Challenge therefore never extends
     * the displayed countdown, while a ModeState/OpenGui snapshot can pull a drifted one earlier.
     */
    public static long adoptOrClampDeadline(long currentDeadlineMillis, long nowMillis, int remainingSeconds, long hardMaxMs) {
        int sec = Math.max(0, Math.min(3600, remainingSeconds));
        long candidate = nowMillis + sec * 1000L;
        long next;
        if (currentDeadlineMillis <= nowMillis) {
            next = candidate;
        } else {
            next = Math.min(currentDeadlineMillis, candidate);
        }
        if (hardMaxMs > 0L && next > nowMillis + hardMaxMs) {
            next = nowMillis + hardMaxMs;
        }
        return next;
    }

    /** Remaining seconds shown in GUI/title/chat from an absolute deadline (ceil, never negative). */
    public static int remainingSeconds(long deadlineMillis, long nowMillis) {
        long left = deadlineMillis - nowMillis;
        return (int) Math.max(0L, (left + 999L) / 1000L);
    }

    /** Attempts row: LOGIN form only and only a real server count (0xFF / unknown hidden). */
    public static boolean showAttempts(boolean registerForm, int remainingAttempts) {
        return !registerForm && remainingAttempts >= 0 && remainingAttempts <= 0xFE;
    }

    /**
     * Actionbar "Attempts left" value: shown on BOTH Register and Login forms (2026-12-25
     * clarification). Uses the real server counter when known; an unknown 0xFF value (or a
     * value outside the wire byte range) falls back to the configured max attempts.
     */
    public static int actionbarAttempts(int remainingAttempts, int fallbackMax) {
        if (remainingAttempts >= 0 && remainingAttempts <= 0xFE) {
            return remainingAttempts;
        }
        if (fallbackMax < 0) {
            return 0;
        }
        return Math.min(fallbackMax, 0xFE);
    }

    /**
     * True when the persistent reminder block (title + subtitle + actionbar) must be (re)sent
     * from scratch: not shown yet, the form changed (Register/Login), or the effective locale
     * changed (a late ClientSettings packet / language switch) — in which case ALL THREE
     * components are refreshed in the new language, not only the actionbar.
     */
    public static boolean titleNeedsRestart(boolean titleShown, int titleForm, int form,
                                            String titleLocale, String effectiveLocale) {
        if (!titleShown || titleForm != form) {
            return true;
        }
        String a = titleLocale == null ? "" : titleLocale;
        String b = effectiveLocale == null ? "" : effectiveLocale;
        return !a.equals(b);
    }

    private UxPolicy() {
    }
}
