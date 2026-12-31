package io.github.codfish789.unilogin.core;

/**
 * Pure deadline arithmetic for the auth episode. A session only times out once its deadline has been
 * armed; an unarmed/default deadline (0) must never be treated as elapsed (the async arrival
 * resolution window sits between session creation and the first Challenge).
 */
public final class DeadlinePolicy {
    private DeadlinePolicy() {
    }

    /** Computes an absolute deadline from a start time and a timeout in seconds. */
    public static long arm(long nowMs, int timeoutSeconds) {
        return nowMs + Math.max(0, timeoutSeconds) * 1000L;
    }

    /** True only when the deadline is armed (non-zero) and has been reached. */
    public static boolean isExpired(boolean deadlineActive, long deadlineAtMs, long nowMs) {
        return deadlineActive && deadlineAtMs > 0 && nowMs >= deadlineAtMs;
    }
}
